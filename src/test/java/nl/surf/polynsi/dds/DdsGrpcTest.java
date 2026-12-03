package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.google.protobuf.ByteString;
import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.netty.NettyChannelBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.DiscoveryRequesterGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentEvent;
import org.ogf.nsi.grpc.discovery.DocumentType;
import org.ogf.nsi.grpc.discovery.GetDocumentRequest;
import org.ogf.nsi.grpc.discovery.NotifyRequest;
import org.ogf.nsi.grpc.discovery.NotifyResponse;
import org.ogf.nsi.grpc.discovery.Subscription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/*
 * PolyNSI against a real gRPC peer on both sides: the message size limits of the shipped application.properties,
 * and what gRPC itself answers for a call that SuPA does not implement.
 */
@SpringBootTest(
        properties = {
            "polynsi.dds.external-base-url=https://nsi.example.org/dds",
            "polynsi.dds.allowed-callback-prefixes[0]=https://dds.example.org/",
        })
@AutoConfigureMockMvc
class DdsGrpcTest {

    private static final int DOCUMENT_SIZE = 6 * 1024 * 1024;

    // An older SuPA: it serves GetDocument and has not heard of the subscription calls.
    private static final Server suPA = startSuPA();
    private static final int polyNsiGrpcPort = freePort();

    private static Server startSuPA() {
        try {
            return ServerBuilder.forPort(0)
                    .addService(new DiscoveryProviderGrpc.DiscoveryProviderImplBase() {
                        @Override
                        public void getDocument(GetDocumentRequest request, StreamObserver<Document> observer) {
                            observer.onNext(document());
                            observer.onCompleted();
                        }
                    })
                    .build()
                    .start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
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
        return Document.newBuilder()
                .setType(DocumentType.DOCUMENT_TYPE_TOPOLOGY)
                .setId("urn:ogf:network:example.org:2026")
                .setNsa("urn:ogf:network:example.org:2026:nsa:supa")
                .setVersion(Timestamp.newBuilder()
                        .setSeconds(Instant.parse("2026-12-03T13:44:27Z").getEpochSecond()))
                .setExpires(Timestamp.newBuilder()
                        .setSeconds(Instant.parse("2026-12-10T13:44:27Z").getEpochSecond()))
                .setContent(ByteString.copyFrom("x".repeat(DOCUMENT_SIZE), StandardCharsets.US_ASCII))
                .build();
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

        mvc.perform(get("/dds/subscriptions/0c3f7a52-39e4-4b1c-9d6e-5b1a7a0d2f10"))
                .andExpect(status().isServiceUnavailable());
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
                            .setSubscription(Subscription.newBuilder()
                                    .setId("0c3f7a52-39e4-4b1c-9d6e-5b1a7a0d2f10")
                                    .setCallback("https://evil.example/n"))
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
