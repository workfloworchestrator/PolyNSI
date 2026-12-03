package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DdsAuthorizationStartupTest {

    private static DdsAuthorization authorization(AuthorizeDnType type, String externalBaseUrl, String... dns)
            throws Exception {
        ClientCertificateProperties clientCertificateProperties = new ClientCertificateProperties();
        clientCertificateProperties.setAuthorizeDnType(type);
        clientCertificateProperties.setDistinguishedNames(List.of("CN=safnari,O=SURF,C=NL"));
        DdsProperties properties = new DdsProperties();
        properties.setExternalBaseUrl(externalBaseUrl);
        properties.setDistinguishedNames(List.of(dns));
        return new DdsAuthorization(properties, clientCertificateProperties, new DdsPaths(properties), new DdsXml());
    }

    private record Answer(int status, boolean reachedTheEndpoint) {}

    private static Answer ask(DdsAuthorization authorization, String client) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.addHeader("ssl-client-subject-dn", client);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        authorization.doFilter(request, response, chain);
        return new Answer(response.getStatus(), chain.getRequest() != null);
    }

    @ParameterizedTest(name = "{0}, base url {1}")
    @CsvSource(value = {"NO, https://nsi.example.org/dds", "NO, ", "NGINX_TLS_CLIENT_SUBJECT_DN, "})
    void anEmptyListDoesNotStopPolyNsiUnlessTheSubscriptionApiIsOnAndDnsAreChecked(
            AuthorizeDnType type, String externalBaseUrl) {
        assertDoesNotThrow(() -> authorization(type, externalBaseUrl));
    }

    @Test
    void anEmptyListStopsPolyNsiWhenTheSubscriptionApiIsOnAndDnsAreChecked() {
        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> authorization(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, "https://nsi.example.org/dds"));

        assertEquals(
                "authorize-dn-type is on but polynsi.dds.distinguished-names is empty: "
                        + "the DDS endpoints refuse every client",
                failure.getMessage());
    }

    @Test
    void theDocumentsRefuseEveryoneWhenTheListIsEmptyAndDnsAreChecked() throws Exception {
        DdsAuthorization authorization = authorization(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, null);

        assertEquals(new Answer(403, false), ask(authorization, "CN=safnari,O=SURF,C=NL"));
    }

    @Test
    void nothingIsCheckedWithoutAuthorizeDnType() throws Exception {
        DdsAuthorization authorization = authorization(AuthorizeDnType.NO, null, "CN=nsi-dds,O=SURF,C=NL");

        assertEquals(new Answer(200, true), ask(authorization, "CN=anyone,O=Else,C=XX"));
    }

    @Test
    void aListedDnThatIsNoDnStopsPolyNsi() {
        assertThrows(
                IllegalArgumentException.class,
                () -> authorization(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, null, "not a DN"));
    }

    // The log filter reads the client from the request, so that the DN is resolved once.
    @Test
    void theClientIsLeftOnTheRequestForTheLogFilter() throws Exception {
        DdsAuthorization authorization =
                authorization(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, null, "CN=nsi-dds,O=SURF,C=NL");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.addHeader("ssl-client-subject-dn", "CN=evil,O=Evil,C=XX");
        MockHttpServletRequest noClient = new MockHttpServletRequest("GET", "/topology");

        authorization.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        authorization.doFilter(noClient, new MockHttpServletResponse(), new MockFilterChain());

        assertNotNull(request.getAttribute(DdsAuthorization.CLIENT_ATTRIBUTE));
        assertNull(noClient.getAttribute(DdsAuthorization.CLIENT_ATTRIBUTE));
    }
}
