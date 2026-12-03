package nl.surf.polynsi;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.logging.Logger;
import javax.security.auth.x500.X500Principal;

/*
 * Finds the subject DN of the client of a request, from where `authorize-dn-type` says it is: the certificate that
 * Jetty verified in the TLS session, or a header that the proxy in front of PolyNSI sets. Used for the SOAP service
 * and for the DDS endpoints, each with its own list of allowed DNs.
 */
public class ClientDnResolver {

    // The DN cannot be found; the message says why. `received` is the header value that could not be read, if any.
    public static class Failure extends RuntimeException {
        private final String received;

        public Failure(String message) {
            this(message, null);
        }

        public Failure(String message, String received) {
            super(message);
            this.received = received;
        }

        public String getReceived() {
            return received;
        }
    }

    private static final Logger LOG = Logger.getLogger(ClientDnResolver.class.getName());
    private final ClientCertificateProperties clientCertificateProperties;

    public ClientDnResolver(ClientCertificateProperties clientCertificateProperties) {
        this.clientCertificateProperties = clientCertificateProperties;
    }

    public X500Principal resolve(HttpServletRequest request) {
        AuthorizeDnType type = clientCertificateProperties.getAuthorizeDnType();
        return switch (type) {
            case JAKARTA_SERVLET_TLS_CLIENT_CERT -> fromCertificateAttribute(request);
            case NGINX_TLS_CLIENT_SUBJECT_DN, TRAEFIK_TLS_CLIENT_SUBJECT_DN -> fromSubjectDnHeader(request);
            case TRAEFIK_TLS_CLIENT_CERT -> fromPemHeader(request);
            default -> throw new Failure("unsupported AuthorizeDnType: " + type);
        };
    }

    private X500Principal fromCertificateAttribute(HttpServletRequest request) {
        X509Certificate[] certificates = (X509Certificate[])
                request.getAttribute(ClientCertificateProperties.JAKARTA_SERVLET_TLS_CLIENT_CERT_ATTRIBUTE);
        if (certificates == null || certificates.length == 0)
            throw new Failure("Client certificate not found on incoming request");
        return certificates[0].getSubjectX500Principal();
    }

    private X500Principal fromSubjectDnHeader(HttpServletRequest request) {
        String headerValue = headerValue(request);
        // ASSUME this DN has been sanitized by layer above, and is in RFC2253 format.
        // Parse with the same OID map as the allow-list so equivalent DNs parse identically.
        try {
            return ClientPrincipals.parsePrincipal(headerValue);
        } catch (Exception e) {
            throw new Failure(headerName() + " header does not contain valid RFC2253 name", headerValue);
        }
    }

    // Decode Traefik PEM, see ClientCertificateProperties for format.
    private X500Principal fromPemHeader(HttpServletRequest request) {
        String headerValue = headerValue(request);
        try {
            // A chain is sent as comma-separated PEM blocks with the client (leaf)
            // certificate first, intermediates following. (Undocumented by Traefik.)
            // https://github.com/keycloak/keycloak/issues/46395#issuecomment-3915177071
            String base64String = headerValue.split(",")[0];
            // CertificateFactory accepts a Base64 certificate bounded by the BEGIN/END
            // markers; line wrapping is not required.
            // https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/security/cert/CertificateFactory.html#generateCertificate(java.io.InputStream)
            String pemString = "-----BEGIN CERTIFICATE-----\n" + base64String + "-----END CERTIFICATE-----\n";
            ByteArrayInputStream pemStream = new ByteArrayInputStream(pemString.getBytes());
            X509Certificate cert =
                    (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(pemStream);
            return cert.getSubjectX500Principal();
        } catch (Exception e) {
            LOG.fine("Error processing PEM cert: " + e.getMessage());
            throw new Failure(headerName() + " header does not contain valid PEM certificate", headerValue);
        }
    }

    private String headerName() {
        return clientCertificateProperties.getTlsClientAuthNHeader();
    }

    private String headerValue(HttpServletRequest request) {
        String headerValue = request.getHeader(headerName());
        if (headerValue == null) {
            LOG.fine("Expected HTTP header " + headerName() + " missing.");
            throw new Failure(headerName() + " header not found on HTTP request");
        }
        LOG.fine(() -> "Found HTTP header " + headerName() + ": " + headerValue);
        return headerValue;
    }
}
