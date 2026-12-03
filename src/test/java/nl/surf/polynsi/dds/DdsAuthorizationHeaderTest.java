package nl.surf.polynsi.dds;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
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
                Arguments.of(HttpMethod.DELETE, "/dds/subscriptions/" + ID));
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
        MockHttpServletRequestBuilder builder = request(method, uri).content("<x/>");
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
}
