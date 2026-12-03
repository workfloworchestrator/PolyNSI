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
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/*
 * Lets only the clients in `polynsi.dds.distinguished-names` use the DDS endpoints, when `authorize-dn-type` is not `no`.
 *
 * A servlet filter, not a handler interceptor, so that it also answers a request that no controller handles: an unknown
 * path, OPTIONS or an unsupported method gets the same 403.
 */
@Component
@Order(110)
public class DdsAuthorization extends OncePerRequestFilter {

    // The DN of the client, for DdsRequestLogFilter: set as soon as it is known, also when the client is refused.
    static final String CLIENT_ATTRIBUTE = DdsAuthorization.class.getName() + ".client";

    private static final Logger LOG = Logger.getLogger(DdsAuthorization.class.getName());
    private static final int MAX_LOGGED_HEADER = 120;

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
        this.paths = paths;
        this.xml = xml;
        this.enabled = clientCertificateProperties.getAuthorizeDnType() != AuthorizeDnType.NO;
        this.clientDnResolver = new ClientDnResolver(clientCertificateProperties);
        this.clientPrincipals = new ClientPrincipals(properties.getDistinguishedNames());
        if (enabled && clientPrincipals.numberOfAllowedPrincipals() == 0) {
            // An empty list is a mistake when the subscription API is on. Without it only the documents are served,
            // and they are not in use unless routed here: PolyNSI starts as before.
            String problem = "authorize-dn-type is on but polynsi.dds.distinguished-names is empty: "
                    + "the DDS endpoints refuse every client";
            if (properties.getExternalBaseUrl() != null) throw new IllegalStateException(problem);
            LOG.info(problem);
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled || !paths.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String refusal = refusal(request);
        if (refusal == null) {
            chain.doFilter(request, response);
            return;
        }
        LOG.warning("DDS %s %s refused: %s".formatted(request.getMethod(), request.getRequestURI(), refusal));
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(DdsProperties.MEDIA_TYPE);
        response.getOutputStream()
                .write(xml.error(HttpStatus.FORBIDDEN, "client is not authorized", request.getRequestURI()));
    }

    // Why the client is refused, or null when it is allowed.
    private String refusal(HttpServletRequest request) {
        try {
            X500Principal client = clientDnResolver.resolve(request);
            request.setAttribute(CLIENT_ATTRIBUTE, client);
            return clientPrincipals.isAllowedPrincipal(client)
                    ? null
                    : client.getName(X500Principal.RFC2253) + " is not in polynsi.dds.distinguished-names";
        } catch (ClientDnResolver.Failure e) {
            // What the proxy sent tells an unexpected format from a missing header.
            return e.getMessage()
                    + (e.getReceived() == null
                            ? ""
                            : ", received: " + StringUtils.truncate(e.getReceived(), MAX_LOGGED_HEADER));
        }
    }
}
