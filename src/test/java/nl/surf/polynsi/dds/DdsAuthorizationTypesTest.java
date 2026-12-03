package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.security.cert.X509Certificate;
import java.util.List;
import javax.security.auth.x500.X500Principal;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import nl.surf.polynsi.TestCertificates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/*
 * The DDS endpoints find the client DN where authorize-dn-type says, for every type: the certificate of direct TLS and
 * the headers of nginx and of Traefik.
 */
class DdsAuthorizationTypesTest {

    private static final String ALLOWED = "CN=nsi-dds,O=SURF,C=NL";
    private static final String HEADER = "X-Test-Client";

    // Every type that checks the DN.
    @Retention(RetentionPolicy.RUNTIME)
    @EnumSource(
            value = AuthorizeDnType.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {"NO"})
    private @interface CheckedTypes {}

    private record Answer(int status, boolean reachedTheEndpoint) {}

    private static DdsAuthorization authorization(AuthorizeDnType type) throws Exception {
        ClientCertificateProperties clientCertificateProperties = new ClientCertificateProperties();
        clientCertificateProperties.setAuthorizeDnType(type);
        clientCertificateProperties.setTlsClientAuthNHeader(HEADER);
        DdsProperties properties = new DdsProperties();
        properties.setDistinguishedNames(List.of(ALLOWED));
        return new DdsAuthorization(properties, clientCertificateProperties, new DdsPaths(properties), new DdsXml());
    }

    // The request of a client, as the proxy or the servlet container shows it for the type.
    private static MockHttpServletRequest requestOf(AuthorizeDnType type, String dn) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        X509Certificate certificate = TestCertificates.selfSigned(dn);
        switch (type) {
            case JAKARTA_SERVLET_TLS_CLIENT_CERT ->
                request.setAttribute("jakarta.servlet.request.X509Certificate", new X509Certificate[] {certificate});
            case TRAEFIK_TLS_CLIENT_CERT -> request.addHeader(HEADER, TestCertificates.traefikHeader(certificate));
            default -> request.addHeader(HEADER, dn);
        }
        return request;
    }

    private static Answer ask(AuthorizeDnType type, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        authorization(type).doFilter(request, response, chain);
        return new Answer(response.getStatus(), chain.getRequest() != null);
    }

    @ParameterizedTest
    @CheckedTypes
    void theListedClientIsServed(AuthorizeDnType type) throws Exception {
        MockHttpServletRequest request = requestOf(type, ALLOWED);

        assertEquals(new Answer(200, true), ask(type, request));
        assertEquals(new X500Principal(ALLOWED), request.getAttribute(DdsAuthorization.CLIENT_ATTRIBUTE));
    }

    @ParameterizedTest
    @CheckedTypes
    void aClientThatIsNotListedIsRefusedButItsDnIsKnownForTheLog(AuthorizeDnType type) throws Exception {
        MockHttpServletRequest request = requestOf(type, "CN=evil,O=Evil,C=XX");

        assertEquals(new Answer(403, false), ask(type, request));
        assertNotNull(request.getAttribute(DdsAuthorization.CLIENT_ATTRIBUTE));
    }

    @ParameterizedTest
    @CheckedTypes
    void aRequestWithoutAClientIsRefused(AuthorizeDnType type) throws Exception {
        assertEquals(new Answer(403, false), ask(type, new MockHttpServletRequest("GET", "/topology")));
    }

    // What the proxy sent is in the log, to tell a header in an unexpected format from a missing one.
    @Test
    void aHeaderThatIsNoDnIsRefusedAndLoggedWithWhatWasReceived() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.addHeader(HEADER, "this is not a DN");
        Answer answer;
        List<String> messages;
        try (LogCapture log = new LogCapture(DdsAuthorization.class)) {
            answer = ask(AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN, request);
            messages = log.messages();
        }

        assertEquals(new Answer(403, false), answer);
        assertEquals(1, messages.size());
        assertTrue(messages.getFirst().contains("header does not contain valid RFC2253 name"), messages.getFirst());
        assertTrue(messages.getFirst().contains("received: this is not a DN"), messages.getFirst());
    }

    @Test
    void aVeryLongHeaderIsCutOffInTheLog() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.addHeader(HEADER, "x".repeat(5000));
        List<String> messages;
        try (LogCapture log = new LogCapture(DdsAuthorization.class)) {
            ask(AuthorizeDnType.TRAEFIK_TLS_CLIENT_CERT, request);
            messages = log.messages();
        }

        assertTrue(messages.getFirst().length() < 400, "" + messages.getFirst().length());
        assertTrue(messages.getFirst().endsWith("..."), messages.getFirst());
    }

    @Test
    void theCertificateOfDirectTlsIsNeverLoggedAsAHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.addHeader(HEADER, "CN=spoofed,O=Evil,C=XX");
        List<String> messages;
        try (LogCapture log = new LogCapture(DdsAuthorization.class)) {
            ask(AuthorizeDnType.JAKARTA_SERVLET_TLS_CLIENT_CERT, request);
            messages = log.messages();
        }

        assertTrue(messages.getFirst().contains("Client certificate not found"), messages.getFirst());
        assertFalse(messages.getFirst().contains("received"), messages.getFirst());
    }
}
