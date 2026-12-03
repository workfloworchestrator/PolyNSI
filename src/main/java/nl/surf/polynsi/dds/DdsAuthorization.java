package nl.surf.polynsi.dds;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.logging.Logger;
import javax.security.auth.x500.X500Principal;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import nl.surf.polynsi.ClientDnResolver;
import nl.surf.polynsi.ClientPrincipals;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/*
 * Lets only the clients in `polynsi.dds.distinguished-names` use the DDS endpoints: the subscription API and the
 * discovery and topology documents. In a typical deployment that is the nsi-dds in front of PolyNSI. The DN comes from
 * where `nl.surf.polynsi.client.certificate.authorize-dn-type` says, as for SOAP, and with type `no` nothing is checked.
 *
 * This is a servlet filter, not a handler interceptor, so that it answers every request on a DDS path: also one that
 * no controller handles (an unknown path, OPTIONS, a method that is not supported) gets `403`, not a status that tells
 * an unauthorized client more. It runs inside DdsRequestLogFilter, which logs the answer.
 */
@Component
@Order(DdsAuthorization.ORDER)
public class DdsAuthorization extends OncePerRequestFilter {

    static final int ORDER = 110;

    // The DN of the client, for DdsRequestLogFilter: set as soon as it is known, also when the client is refused.
    static final String CLIENT_ATTRIBUTE = DdsAuthorization.class.getName() + ".client";

    private static final Logger LOG = Logger.getLogger(DdsAuthorization.class.getName());
    private static final int MAX_LOGGED_HEADER = 120;

    private final DdsProperties properties;
    private final ClientCertificateProperties clientCertificateProperties;
    private final DdsPaths paths;
    private final DdsXml xml;
    private final boolean enabled;
    private final ClientDnResolver clientDnResolver;
    private final ClientPrincipals clientPrincipals;

    public DdsAuthorization(
            DdsProperties properties,
            ClientCertificateProperties clientCertificateProperties,
            DdsPaths paths,
            DdsXml xml) {
        this.properties = properties;
        this.clientCertificateProperties = clientCertificateProperties;
        this.paths = paths;
        this.xml = xml;
        this.enabled = clientCertificateProperties.getAuthorizeDnType() != AuthorizeDnType.NO;
        this.clientDnResolver = new ClientDnResolver(clientCertificateProperties);
        this.clientPrincipals = new ClientPrincipals(properties.getDistinguishedNames());
        if (enabled && clientPrincipals.numberOfAllowedPrincipals() == 0) refuseEveryone();
    }

    /*
     * With the subscription API on, an empty list is a configuration mistake, so PolyNSI does not start. Without it
     * the documents are the only DDS endpoints, and they are not in use unless routed here: PolyNSI starts as before.
     */
    private void refuseEveryone() {
        String problem = "authorize-dn-type is on but polynsi.dds.distinguished-names is empty: "
                + "the DDS endpoints refuse every client";
        if (properties.getExternalBaseUrl() != null) throw new IllegalStateException(problem);
        LOG.info(problem);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled || !paths.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        X500Principal client = resolve(request);
        if (client == null || !clientPrincipals.isAllowedPrincipal(client)) {
            if (client != null)
                LOG.warning("DDS %s %s refused: %s is not in polynsi.dds.distinguished-names"
                        .formatted(
                                request.getMethod(), request.getRequestURI(), client.getName(X500Principal.RFC2253)));
            refuse(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    // The client, or null when the request does not say who it is.
    private X500Principal resolve(HttpServletRequest request) {
        try {
            X500Principal client = clientDnResolver.resolve(request);
            request.setAttribute(CLIENT_ATTRIBUTE, client);
            return client;
        } catch (ClientDnResolver.Failure e) {
            LOG.warning("DDS %s %s refused: %s%s"
                    .formatted(request.getMethod(), request.getRequestURI(), e.getMessage(), received(request)));
            return null;
        }
    }

    // What the proxy sent, to tell an unexpected format from a missing header. Not for the certificate of direct TLS.
    private String received(HttpServletRequest request) {
        if (clientCertificateProperties.getAuthorizeDnType() == AuthorizeDnType.JAKARTA_SERVLET_TLS_CLIENT_CERT)
            return "";
        String value = request.getHeader(clientCertificateProperties.getTlsClientAuthNHeader());
        if (value == null) return "";
        return ", received: "
                + (value.length() > MAX_LOGGED_HEADER ? value.substring(0, MAX_LOGGED_HEADER) + "..." : value);
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(
                MediaType.parseMediaType(DdsProperties.MEDIA_TYPE).toString());
        response.getOutputStream()
                .write(xml.error(
                        HttpStatus.FORBIDDEN.value(),
                        HttpStatus.FORBIDDEN.getReasonPhrase(),
                        "client is not authorized",
                        request.getRequestURI()));
    }
}
