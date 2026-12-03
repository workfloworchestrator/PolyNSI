package nl.surf.polynsi.dds;

import static nl.surf.polynsi.dds.DdsTestData.ID;
import static nl.surf.polynsi.dds.DdsTestData.topologyDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.google.protobuf.ByteString;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.NettyChannelBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.ogf.nsi.grpc.discovery.DeleteSubscriptionResponse;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.DiscoveryRequesterGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentEvent;
import org.ogf.nsi.grpc.discovery.GetDocumentRequest;
import org.ogf.nsi.grpc.discovery.NotifyRequest;
import org.ogf.nsi.grpc.discovery.NotifyResponse;
import org.ogf.nsi.grpc.discovery.Subscription;
import org.ogf.nsi.grpc.discovery.SubscriptionIdRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.test.web.servlet.MockMvc;

/*
 * PolyNSI against a real gRPC peer on both sides: the message size limits of the shipped application.properties,
 * and what gRPC itself answers for a call that SuPA does not implement.
 */
@SpringBootTest(
        properties = {
            "polynsi.dds.external-base-url=https://nsi.example.org/dds",
            "polynsi.dds.allowed-callback-prefixes[0]=https://dds.example.org/",
            "polynsi.dds.grpc-deadline=2s",
        })
@AutoConfigureMockMvc
class DdsGrpcTest {

    private static final int DOCUMENT_SIZE = 6 * 1024 * 1024;
    private static final long STALL_MILLIS = 8000;

    // An older SuPA: it serves GetDocument, has not heard of most subscription calls, and stalls on DeleteSubscription.
    private static final Server suPA = startSuPA();
    private static final int polyNsiGrpcPort = TestSocketUtils.findAvailableTcpPort();

    private static Server startSuPA() {
        try {
            return ServerBuilder.forPort(0)
                    .addService(new DiscoveryProviderGrpc.DiscoveryProviderImplBase() {
                        @Override
                        public void getDocument(GetDocumentRequest request, StreamObserver<Document> observer) {
                            observer.onNext(document());
                            observer.onCompleted();
                        }

                        @Override
                        public void deleteSubscription(
                                SubscriptionIdRequest request, StreamObserver<DeleteSubscriptionResponse> observer) {
                            try {
                                Thread.sleep(STALL_MILLIS);
                                observer.onNext(DeleteSubscriptionResponse.getDefaultInstance());
                                observer.onCompleted();
                            } catch (InterruptedException | StatusRuntimeException e) {
                                // The client gave up, or the server is shutting down.
                            }
                        }
                    })
                    .build()
                    .start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void connectToTheFakeSuPA(DynamicPropertyRegistry registry) {
        registry.add(
                "spring.grpc.client.channel.connection-provider.target", () -> "static://localhost:" + suPA.getPort());
        registry.add("spring.grpc.server.port", () -> polyNsiGrpcPort);
    }

    @AfterAll
    static void stopSuPA() {
        suPA.shutdownNow();
    }

    private static Document document() {
        return topologyDocument(ByteString.copyFrom("x".repeat(DOCUMENT_SIZE), StandardCharsets.US_ASCII));
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void aDocumentLargerThanTheGrpcDefaultOf4MiBIsServed() throws Exception {
        byte[] served = mvc.perform(get("/topology"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        assertEquals(DOCUMENT_SIZE, served.length);
    }

    @Test
    void aSuPAThatDoesNotImplementTheSubscriptionCallsGives503() throws Exception {
        mvc.perform(
                        post("/dds/subscriptions")
                                .content(
                                        """
                                <d:subscriptionRequest xmlns:d="http://schemas.ogf.org/nsi/2014/02/discovery/types">
                                <requesterId>urn:aggregator</requesterId><callback>https://dds.example.org/n</callback>
                                </d:subscriptionRequest>"""))
                .andExpect(status().isServiceUnavailable());

        mvc.perform(get("/dds/subscriptions/" + ID)).andExpect(status().isServiceUnavailable());
    }

    // The deadline comes from DiscoveryDeadlineInterceptor, which the channel applies to the discovery calls.
    @Test
    void aSuPAThatStallsIsGivenUpOnAfterTheDeadline() throws Exception {
        long started = System.nanoTime();

        mvc.perform(delete("/dds/subscriptions/" + ID)).andExpect(status().isServiceUnavailable());

        long millis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        assertTrue(millis < STALL_MILLIS / 2, "answered after " + millis + " ms");
    }

    @Test
    void aNotificationLargerThanTheGrpcDefaultOf4MiBIsAccepted() {
        ManagedChannel channel = NettyChannelBuilder.forAddress("localhost", polyNsiGrpcPort)
                .usePlaintext()
                .maxInboundMessageSize(16 * 1024 * 1024)
                .build();
        try {
            NotifyResponse response = DiscoveryRequesterGrpc.newBlockingStub(channel)
                    .notify(NotifyRequest.newBuilder()
                            .setSubscription(Subscription.newBuilder().setId(ID).setCallback("https://evil.example/n"))
                            .setProviderId("urn:ogf:network:example.org:2026:nsa:supa")
                            .setEvent(DocumentEvent.DOCUMENT_EVENT_NEW)
                            .addDocuments(document())
                            .build());

            // The message got as far as the allow-list, which refuses the callback: nothing was sent.
            assertEquals(0, response.getHttpStatus());
            assertEquals("callback is not allowed", response.getDetail());
        } finally {
            channel.shutdownNow();
        }
    }
}
