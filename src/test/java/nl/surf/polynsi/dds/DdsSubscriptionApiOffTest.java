package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentEvent;
import org.ogf.nsi.grpc.discovery.DocumentType;
import org.ogf.nsi.grpc.discovery.NotifyRequest;
import org.ogf.nsi.grpc.discovery.NotifyResponse;
import org.ogf.nsi.grpc.discovery.Subscription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/*
 * A deployment that has not configured the DDS provider function, or leaves the base URL blank, keeps working as before.
 */
@SpringBootTest(
        properties = {
            "polynsi.dds.external-base-url=",
            "polynsi.dds.allowed-callback-prefixes[0]=http://127.0.0.1:9/",
            "spring.grpc.server.port=0",
        })
@AutoConfigureMockMvc
class DdsSubscriptionApiOffTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NotificationSender sender;

    @MockitoBean
    private DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider;

    @Test
    void thereIsNoSubscriptionApi() throws Exception {
        assertTrue(context.getBeansOfType(SubscriptionController.class).isEmpty());
        mvc.perform(post("/dds/subscriptions").content("<x/>")).andExpect(status().isNotFound());
    }

    @Test
    void theDocumentsAreStillServed() throws Exception {
        when(discoveryProvider.withDeadlineAfter(anyLong(), any())).thenReturn(discoveryProvider);
        when(discoveryProvider.getDocument(any())).thenReturn(Document.getDefaultInstance());

        mvc.perform(get("/discovery")).andExpect(status().isOk());
    }

    @Test
    void aNotificationWithoutABaseUrlIsNotSent() {
        NotifyResponse response = sender.send(NotifyRequest.newBuilder()
                .setSubscription(Subscription.newBuilder()
                        .setId("0c3f7a52-39e4-4b1c-9d6e-5b1a7a0d2f10")
                        .setCallback("http://127.0.0.1:9/n"))
                .setEvent(DocumentEvent.DOCUMENT_EVENT_NEW)
                .addDocuments(Document.newBuilder().setType(DocumentType.DOCUMENT_TYPE_NSA))
                .build());

        assertEquals(0, response.getHttpStatus());
        assertTrue(response.getDetail().contains("polynsi.dds.external-base-url is not set"), response.getDetail());
    }
}
