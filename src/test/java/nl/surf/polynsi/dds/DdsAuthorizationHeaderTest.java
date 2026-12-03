package nl.surf.polynsi.dds;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.Subscription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/*
 * Behind a proxy that passes the subject DN of the client in a header: only the client in
 * `polynsi.dds.distinguished-names` gets to the DDS endpoints. The DNs of the SOAP clients do not count.
 */
@SpringBootTest(
        properties = {
            "nl.surf.polynsi.client.certificate.authorize-dn-type=nginx-tls-client-subject-dn",
            "nl.surf.polynsi.client.certificate.tls-client-auth-n-header=ssl-client-subject-dn",
            "nl.surf.polynsi.client.certificate.distinguished-names[0]=CN=safnari,O=SURF,C=NL",
            "polynsi.dds.distinguished-names[0]=CN=nsi-dds,O=SURF,C=NL",
            "polynsi.dds.external-base-url=https://nsi.example.org/dds",
            "polynsi.dds.allowed-callback-prefixes[0]=https://dds.example.org/",
            "spring.grpc.server.port=0",
        })
@AutoConfigureMockMvc
class DdsAuthorizationHeaderTest {

    private static final String HEADER = "ssl-client-subject-dn";
    private static final String ID = "0c3f7a52-39e4-4b1c-9d6e-5b1a7a0d2f10";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider;

    @BeforeEach
    void stubSuPA() {
        when(discoveryProvider.withDeadlineAfter(anyLong(), any())).thenReturn(discoveryProvider);
        when(discoveryProvider.getDocument(any())).thenReturn(Document.getDefaultInstance());
        when(discoveryProvider.getSubscription(any())).thenReturn(Subscription.getDefaultInstance());
    }

    private static Stream<Arguments> endpoints() {
        return Stream.of(
                Arguments.of(HttpMethod.GET, "/discovery"),
                Arguments.of(HttpMethod.GET, "/topology"),
                Arguments.of(HttpMethod.POST, "/dds/subscriptions"),
                Arguments.of(HttpMethod.GET, "/dds/subscriptions?requesterId=urn:aggregator"),
                Arguments.of(HttpMethod.GET, "/dds/subscriptions/" + ID),
                Arguments.of(HttpMethod.DELETE, "/dds/subscriptions/" + ID),
                // no controller handles these: they are refused all the same, not answered with what is there
                Arguments.of(HttpMethod.GET, "/dds"),
                Arguments.of(HttpMethod.GET, "/dds/unknown"),
                Arguments.of(HttpMethod.GET, "/dds/subscriptions/"),
                Arguments.of(HttpMethod.GET, "/topology/"),
                Arguments.of(HttpMethod.OPTIONS, "/topology"),
                Arguments.of(HttpMethod.OPTIONS, "/dds/subscriptions"),
                Arguments.of(HttpMethod.POST, "/topology"),
                Arguments.of(HttpMethod.PUT, "/dds/subscriptions"),
                // a path parameter or an encoding does not get a client past the check
                Arguments.of(HttpMethod.GET, "/topology;x=y"),
                Arguments.of(HttpMethod.GET, "/dds;x=y/subscriptions/" + ID),
                Arguments.of(HttpMethod.GET, "/%64ds/subscriptions/" + ID));
    }

    // The client, as the proxy reports it; null is a request that carries no DN.
    private static Stream<String> clientsThatAreNotAllowed() {
        return Stream.of(null, "CN=safnari,O=SURF,C=NL", "CN=evil,O=Evil,C=XX", "not a DN");
    }

    private static Stream<Arguments> endpointsAndClientsThatAreNotAllowed() {
        return endpoints().flatMap(endpoint -> clientsThatAreNotAllowed()
                .map(client -> Arguments.of(endpoint.get()[0], endpoint.get()[1], client)));
    }

    private MockHttpServletRequestBuilder asClient(HttpMethod method, String uri, String client) {
        // From a URI, not a template: a template would encode the `%` of an encoded path once more.
        MockHttpServletRequestBuilder builder = request(method, URI.create(uri)).content("<x/>");
        return client == null ? builder : builder.header(HEADER, client);
    }

    @ParameterizedTest(name = "{0} {1} as {2}")
    @MethodSource("endpointsAndClientsThatAreNotAllowed")
    void aClientThatIsNotListedIsRefusedWithAnErrorElement(HttpMethod method, String uri, String client)
            throws Exception {
        mvc.perform(asClient(method, uri, client))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("<code>403</code>")))
                .andExpect(content().string(containsString("client is not authorized")));
    }

    // The DN is compared as a DN, not as text.
    @ParameterizedTest
    @ValueSource(strings = {"CN=nsi-dds,O=SURF,C=NL", "CN=nsi-dds, O=SURF, C=NL", "cn=NSI-DDS,o=surf,c=nl"})
    void theListedClientIsServed(String client) throws Exception {
        mvc.perform(asClient(HttpMethod.GET, "/topology", client)).andExpect(status().isOk());
        mvc.perform(asClient(HttpMethod.GET, "/discovery", client)).andExpect(status().isOk());
        mvc.perform(asClient(HttpMethod.GET, "/dds/subscriptions/" + ID, client))
                .andExpect(status().isOk());
        mvc.perform(asClient(HttpMethod.DELETE, "/dds/subscriptions/" + ID, client))
                .andExpect(status().isNoContent());
    }

    @Test
    void theListedClientIsServedWithAPathParameterToo() throws Exception {
        mvc.perform(asClient(HttpMethod.GET, "/topology;x=y", "CN=nsi-dds,O=SURF,C=NL"))
                .andExpect(status().isOk());
    }

    // One line per call, refused calls included, with the DN where the request had one.
    @Test
    void theLogShowsTheStatusAndTheClientOfEveryCall() throws Exception {
        List<String> messages;
        try (LogCapture log = new LogCapture(DdsRequestLogFilter.class)) {
            mvc.perform(asClient(HttpMethod.GET, "/topology", "CN=nsi-dds,O=SURF,C=NL"));
            mvc.perform(asClient(HttpMethod.GET, "/topology;x=y", "CN=evil,O=Evil,C=XX"));
            mvc.perform(asClient(HttpMethod.GET, "/dds/unknown", null));
            messages = log.messages();
        }

        assertEquals(3, messages.size(), messages.toString());
        assertTrue(messages.get(0).contains("DDS GET /topology: status 200"), messages.get(0));
        assertTrue(messages.get(0).contains("client CN=nsi-dds,O=SURF,C=NL"), messages.get(0));
        assertTrue(messages.get(1).contains("DDS GET /topology;x=y: status 403"), messages.get(1));
        assertTrue(messages.get(1).contains("client CN=evil,O=Evil,C=XX"), messages.get(1));
        assertTrue(messages.get(2).contains("DDS GET /dds/unknown: status 403"), messages.get(2));
        assertTrue(!messages.get(2).contains("client"), messages.get(2));
    }
}
