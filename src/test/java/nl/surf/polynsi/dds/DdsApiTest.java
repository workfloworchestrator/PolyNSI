package nl.surf.polynsi.dds;

import static nl.surf.polynsi.dds.DdsTestData.ID;
import static nl.surf.polynsi.dds.DdsTestData.VERSION;
import static nl.surf.polynsi.dds.DdsTestData.timestamp;
import static nl.surf.polynsi.dds.DdsTestData.topologyDocument;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.google.protobuf.ByteString;
import com.sun.net.httpserver.HttpServer;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.xml.bind.JAXBContext;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.xml.transform.stream.StreamSource;
import nl.surf.polynsi.dds.types.NotificationListType;
import nl.surf.polynsi.dds.types.ObjectFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ogf.nsi.grpc.discovery.AddSubscriptionRequest;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.DocumentEvent;
import org.ogf.nsi.grpc.discovery.ListSubscriptionsResponse;
import org.ogf.nsi.grpc.discovery.NotifyRequest;
import org.ogf.nsi.grpc.discovery.NotifyResponse;
import org.ogf.nsi.grpc.discovery.Subscription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(
        properties = {
            "polynsi.dds.external-base-url=https://nsi.example.org/dds/",
            "spring.grpc.server.port=0",
        })
@AutoConfigureMockMvc
class DdsApiTest {

    private static final String DDS_NS = "http://schemas.ogf.org/nsi/2014/02/discovery/types";
    private static final String HREF = "https://nsi.example.org/dds/subscriptions/" + ID;
    private static final String CALLBACK = "https://dds.example.org/dds/notifications";
    private static final String VERSION_HTTP_DATE = "Thu, 03 Dec 2026 13:44:27 GMT";
    private static final byte[] TOPOLOGY = "<topology/>".getBytes(StandardCharsets.UTF_8);

    // Stands in for nsi-dds: keeps what it is sent and answers with a fixed status.
    private static final AtomicReference<byte[]> receivedBody = new AtomicReference<>();
    private static final AtomicReference<String> receivedContentType = new AtomicReference<>();
    private static final AtomicReference<Integer> callbackStatus = new AtomicReference<>(202);
    private static final HttpServer callbackServer = startCallbackServer();
    private static final int closedPort = TestSocketUtils.findAvailableTcpPort();

    private static HttpServer startCallbackServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/notifications", exchange -> {
                receivedBody.set(exchange.getRequestBody().readAllBytes());
                receivedContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                exchange.sendResponseHeaders(callbackStatus.get(), -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void stopCallbackServer() {
        callbackServer.stop(0);
    }

    @DynamicPropertySource
    static void allowTheLocalCallbacks(DynamicPropertyRegistry registry) {
        registry.add("polynsi.dds.allowed-callback-prefixes[0]", () -> "https://dds.example.org/");
        registry.add("polynsi.dds.allowed-callback-prefixes[1]", () -> "http://127.0.0.1:%d/"
                .formatted(callbackServer.getAddress().getPort()));
        registry.add("polynsi.dds.allowed-callback-prefixes[2]", () -> "http://127.0.0.1:%d/".formatted(closedPort));
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NotificationSender sender;

    @MockitoBean
    private DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider;

    // The callback of the stand-in nsi-dds.
    private static String localCallback() {
        return "http://127.0.0.1:%d/notifications"
                .formatted(callbackServer.getAddress().getPort());
    }

    private static Subscription subscription(String callback) {
        return Subscription.newBuilder()
                .setId(ID)
                .setRequesterId("urn:ogf:network:example.org:2026:aggregator")
                .setCallback(callback)
                .setAccept("application/vnd.ogf.nsi.dds.v1+xml")
                .setCreated(timestamp(VERSION))
                .setLastModified(timestamp(VERSION))
                .build();
    }

    private static byte[] gzip(byte[] plain) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(plain);
        }
        return out.toByteArray();
    }

    // The child elements of a schema without elementFormDefault have no namespace.
    private static byte[] subscriptionRequest(String callback) {
        return ("<d:subscriptionRequest xmlns:d=\"%s\"><requesterId>urn:ogf:network:example.org:2026:aggregator</requesterId>"
                        + "<callback>%s</callback></d:subscriptionRequest>")
                .formatted(DDS_NS, callback)
                .getBytes(StandardCharsets.UTF_8);
    }

    @BeforeEach
    void stubSuPA() {
        callbackStatus.set(202);
        receivedBody.set(null);
        when(discoveryProvider.addSubscription(any())).thenReturn(subscription(CALLBACK));
        when(discoveryProvider.getSubscription(any())).thenReturn(subscription(CALLBACK));
        when(discoveryProvider.listSubscriptions(any()))
                .thenReturn(ListSubscriptionsResponse.newBuilder()
                        .addSubscriptions(subscription(CALLBACK))
                        .build());
        when(discoveryProvider.getDocument(any())).thenReturn(topologyDocument(ByteString.copyFrom(TOPOLOGY)));
    }

    @Test
    void aGzipCompressedSubscriptionRequestIsAccepted() throws Exception {
        mvc.perform(post("/dds/subscriptions")
                        .header(HttpHeaders.CONTENT_ENCODING, "gzip")
                        .header(HttpHeaders.ACCEPT, "application/vnd.ogf.nsi.dds.v1+xml")
                        .contentType("application/vnd.ogf.nsi.dds.v1+xml")
                        .content(gzip(subscriptionRequest(CALLBACK))))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, HREF))
                .andExpect(header().string(HttpHeaders.LAST_MODIFIED, VERSION_HTTP_DATE))
                .andExpect(content().contentTypeCompatibleWith("application/vnd.ogf.nsi.dds.v1+xml"))
                .andExpect(content().string(containsString("href=\"" + HREF + "\"")));

        verify(discoveryProvider)
                .addSubscription(AddSubscriptionRequest.newBuilder()
                        .setRequesterId("urn:ogf:network:example.org:2026:aggregator")
                        .setCallback(CALLBACK)
                        .setAccept("application/vnd.ogf.nsi.dds.v1+xml")
                        .build());
    }

    @Test
    void aSubscriptionRequestWithoutGzipIsAccepted() throws Exception {
        mvc.perform(post("/dds/subscriptions").content(subscriptionRequest(CALLBACK)))
                .andExpect(status().isCreated());
    }

    @Test
    void theHrefIsTheSameInTheAnswerTheListTheGetAndTheNotification() throws Exception {
        String hrefAttribute = "href=\"" + HREF + "\"";
        mvc.perform(post("/dds/subscriptions").content(subscriptionRequest(CALLBACK)))
                .andExpect(content().string(containsString(hrefAttribute)));
        mvc.perform(get("/dds/subscriptions").param("requesterId", "urn:ogf:network:example.org:2026:aggregator"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(hrefAttribute)));
        mvc.perform(get("/dds/subscriptions/" + ID))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(hrefAttribute)));

        sender.send(notifyRequest(localCallback()));
        assertEquals(HREF, notificationsReceived().getHref());
    }

    @Test
    void aSubscriptionIsAnsweredWithLastModifiedAnd304WhenNotModified() throws Exception {
        mvc.perform(get("/dds/subscriptions/" + ID))
                .andExpect(status().isOk())
                .andExpect(header().stringValues(HttpHeaders.LAST_MODIFIED, VERSION_HTTP_DATE));
        mvc.perform(get("/dds/subscriptions/" + ID).header(HttpHeaders.IF_MODIFIED_SINCE, VERSION_HTTP_DATE))
                .andExpect(status().isNotModified());
    }

    @Test
    void aListWithoutRequesterIdIs400() throws Exception {
        mvc.perform(get("/dds/subscriptions")).andExpect(status().isBadRequest());
        verify(discoveryProvider, never()).listSubscriptions(any());
    }

    @Test
    void aSubscriptionIsDeleted() throws Exception {
        mvc.perform(delete("/dds/subscriptions/" + ID)).andExpect(status().isNoContent());
    }

    @Test
    void anUnknownSubscriptionIs404() throws Exception {
        when(discoveryProvider.deleteSubscription(any())).thenThrow(new StatusRuntimeException(Status.NOT_FOUND));
        mvc.perform(delete("/dds/subscriptions/" + ID)).andExpect(status().isNotFound());
    }

    @Test
    void aCallbackOutsideTheAllowListIs403AndNotPassedToSuPA() throws Exception {
        mvc.perform(post("/dds/subscriptions").content(subscriptionRequest("https://evil.example/n")))
                .andExpect(status().isForbidden());
        verify(discoveryProvider, never()).addSubscription(any());
    }

    @Test
    void aRequestThatIsNoSubscriptionRequestIs400() throws Exception {
        mvc.perform(post("/dds/subscriptions").content("<nonsense/>")).andExpect(status().isBadRequest());
        mvc.perform(post("/dds/subscriptions")
                        .header(HttpHeaders.CONTENT_ENCODING, "gzip")
                        .content("not gzip"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aRequestWithAnEntityDeclarationIs400() throws Exception {
        String xxe = "<!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<d:subscriptionRequest xmlns:d=\"%s\"><requesterId>&x;</requesterId><callback>%s</callback></d:subscriptionRequest>"
                        .formatted(DDS_NS, CALLBACK);
        mvc.perform(post("/dds/subscriptions").content(xxe)).andExpect(status().isBadRequest());
    }

    @Test
    void theDocumentsAreServedWithLastModifiedAnd304() throws Exception {
        for (String path : new String[] {"/discovery", "/topology"}) {
            MvcResult result = mvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(header().stringValues(HttpHeaders.LAST_MODIFIED, VERSION_HTTP_DATE))
                    .andReturn();
            assertArrayEquals(TOPOLOGY, result.getResponse().getContentAsByteArray());
            mvc.perform(get(path).header(HttpHeaders.IF_MODIFIED_SINCE, VERSION_HTTP_DATE))
                    .andExpect(status().isNotModified());
        }
    }

    @Test
    void aDocumentSuPAHasNotStoredYetIs503() throws Exception {
        when(discoveryProvider.getDocument(any())).thenThrow(new StatusRuntimeException(Status.NOT_FOUND));
        mvc.perform(get("/topology"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"));
    }

    @Test
    void aSuPAThatDoesNotProvideDiscoveryIs503() throws Exception {
        when(discoveryProvider.getDocument(any())).thenThrow(new StatusRuntimeException(Status.UNIMPLEMENTED));
        when(discoveryProvider.addSubscription(any())).thenThrow(new StatusRuntimeException(Status.UNIMPLEMENTED));
        mvc.perform(get("/discovery")).andExpect(status().isServiceUnavailable());
        mvc.perform(post("/dds/subscriptions").content(subscriptionRequest(CALLBACK)))
                .andExpect(status().isServiceUnavailable());
    }

    private static NotifyRequest notifyRequest(String callback) {
        return NotifyRequest.newBuilder()
                .setSubscription(subscription(callback))
                .setProviderId("urn:ogf:network:example.org:2026:nsa:supa")
                .setEvent(DocumentEvent.DOCUMENT_EVENT_UPDATED)
                .addDocuments(topologyDocument(ByteString.copyFrom(TOPOLOGY)))
                .build();
    }

    private static NotificationListType notificationsReceived() throws Exception {
        return JAXBContext.newInstance(ObjectFactory.class)
                .createUnmarshaller()
                .unmarshal(new StreamSource(new ByteArrayInputStream(receivedBody.get())), NotificationListType.class)
                .getValue();
    }

    @Test
    void theNotificationIsInTheFormatNsiDdsBuildsFromAPolledDocument() throws Exception {
        NotifyResponse response = sender.send(notifyRequest(localCallback()));

        assertEquals(202, response.getHttpStatus());
        assertEquals("application/vnd.ogf.nsi.dds.v1+xml", receivedContentType.get());
        NotificationListType notifications = notificationsReceived();
        assertEquals("urn:ogf:network:example.org:2026:nsa:supa", notifications.getProviderId());
        assertEquals(ID, notifications.getId());
        var notification = notifications.getNotification().getFirst();
        assertEquals("Updated", notification.getEvent().value());
        var document = notification.getDocument();
        // As nsi-dds names a document type, so that the pushed copy replaces the polled one.
        assertEquals("vnd.ogf.nsi.topology.v2+xml", document.getType());
        assertEquals("urn:ogf:network:example.org:2026", document.getId());
        assertEquals(VERSION, document.getVersion().toGregorianCalendar().toInstant());
        assertEquals("application/x-gzip", document.getContent().getContentType());
        assertEquals("base64", document.getContent().getContentTransferEncoding());
        byte[] compressed = Base64.getDecoder().decode(document.getContent().getValue());
        assertArrayEquals(TOPOLOGY, new GZIPInputStream(new ByteArrayInputStream(compressed)).readAllBytes());
    }

    @Test
    void theHttpStatusOfTheCallbackIsReturnedWithoutInterpretation() {
        callbackStatus.set(404);
        NotifyResponse response = sender.send(notifyRequest(localCallback()));

        assertEquals(404, response.getHttpStatus());
        assertEquals("Not Found", response.getDetail());
    }

    @Test
    void aTransportErrorIsStatus0WithTheError() {
        NotifyResponse response = sender.send(notifyRequest("http://127.0.0.1:%d/notifications".formatted(closedPort)));

        assertEquals(0, response.getHttpStatus());
        assertTrue(response.getDetail().contains("ConnectException"), response.getDetail());
    }

    @Test
    void aCallbackOutsideTheAllowListGetsNoNotification() {
        NotifyResponse response = sender.send(notifyRequest("https://evil.example/notifications"));

        assertEquals(0, response.getHttpStatus());
        assertEquals("callback is not allowed", response.getDetail());
        assertNull(receivedBody.get());
    }

    @Test
    void anEventThatIsNeitherNewNorUpdatedIsNotSent() {
        NotifyResponse response = sender.send(notifyRequest(localCallback()).toBuilder()
                .setEvent(DocumentEvent.DOCUMENT_EVENT_UNSPECIFIED)
                .build());

        assertEquals(0, response.getHttpStatus());
        assertTrue(response.getDetail().contains("unknown document event"), response.getDetail());
        assertNull(receivedBody.get());
    }
}
