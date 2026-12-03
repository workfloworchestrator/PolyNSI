package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DdsAuthorizationStartupTest {

    private static DdsAuthorization authorization(AuthorizeDnType type, String externalBaseUrl, String... dns) {
        ClientCertificateProperties clientCertificateProperties = new ClientCertificateProperties();
        clientCertificateProperties.setAuthorizeDnType(type);
        clientCertificateProperties.setDistinguishedNames(List.of("CN=safnari,O=SURF,C=NL"));
        DdsProperties properties = new DdsProperties();
        properties.setExternalBaseUrl(externalBaseUrl);
        properties.setDistinguishedNames(List.of(dns));
        return new DdsAuthorization(properties, clientCertificateProperties);
    }

    private static boolean passes(DdsAuthorization authorization, String client) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.addHeader("ssl-client-subject-dn", client);
        return authorization.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @ParameterizedTest(name = "{0}, base url {1}")
    @CsvSource(
            value = {"NO, https://nsi.example.org/dds", "NO, ", "NGINX_TLS_CLIENT_SUBJECT_DN, "},
            ignoreLeadingAndTrailingWhitespace = true)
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
    void theDocumentsRefuseEveryoneWhenTheListIsEmptyAndDnsAreChecked() {
        DdsAuthorization authorization = authorization(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, null);

        DdsException refused = assertThrows(DdsException.class, () -> passes(authorization, "CN=safnari,O=SURF,C=NL"));
        assertEquals(403, refused.getStatus());
    }

    @Test
    void nothingIsCheckedWithoutAuthorizeDnType() {
        DdsAuthorization authorization = authorization(AuthorizeDnType.NO, null, "CN=nsi-dds,O=SURF,C=NL");

        assertEquals(true, passes(authorization, "CN=anyone,O=Else,C=XX"));
    }

    @Test
    void aListedDnThatIsNoDnStopsPolyNsi() {
        assertThrows(
                IllegalArgumentException.class,
                () -> authorization(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, null, "not a DN"));
    }
}
