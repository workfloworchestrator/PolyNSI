package nl.surf.polynsi.dds;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.logging.Logger;
import javax.security.auth.x500.X500Principal;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import nl.surf.polynsi.ClientDnResolver;
import nl.surf.polynsi.ClientPrincipals;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/*
 * Lets only the clients in `polynsi.dds.distinguished-names` use the DDS endpoints: the subscription API and the
 * discovery and topology documents. In a typical deployment that is the nsi-dds in front of PolyNSI. The DN comes from
 * where `nl.surf.polynsi.client.certificate.authorize-dn-type` says, as for SOAP, and with type `no` nothing is checked.
 *
 * A refusal is a DdsException, so it gets the same `error` element as every other DDS failure.
 */
@Component
public class DdsAuthorization implements HandlerInterceptor, WebMvcConfigurer {

    private static final Logger LOG = Logger.getLogger(DdsAuthorization.class.getName());

    private final DdsProperties properties;
    private final boolean enabled;
    private final ClientDnResolver clientDnResolver;
    private final ClientPrincipals clientPrincipals;

    public DdsAuthorization(DdsProperties properties, ClientCertificateProperties clientCertificateProperties) {
        this.properties = properties;
        this.enabled = clientCertificateProperties.getAuthorizeDnType() != AuthorizeDnType.NO;
        this.clientDnResolver = new ClientDnResolver(clientCertificateProperties);
        this.clientPrincipals = new ClientPrincipals(properties.getDistinguishedNames());
        if (enabled && clientPrincipals.numberOfAllowedPrincipals() == 0) refuseEveryone();
    }

    /*
     * With the subscription API on, an empty list is a configuration mistake, so PolyNSI does not start. Without it
     * the documents are the only DDS endpoints: they refuse every client, and PolyNSI starts as before.
     */
    private void refuseEveryone() {
        String problem = "authorize-dn-type is on but polynsi.dds.distinguished-names is empty: "
                + "the DDS endpoints refuse every client";
        if (properties.getExternalBaseUrl() != null) throw new IllegalStateException(problem);
        LOG.warning(problem);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this)
                .addPathPatterns(
                        properties.getPath() + "/**", properties.getDiscoveryPath(), properties.getTopologyPath());
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!enabled) return true;
        X500Principal client = resolve(request);
        if (!clientPrincipals.isAllowedPrincipal(client)) {
            LOG.warning("DDS %s %s refused: %s is not in polynsi.dds.distinguished-names"
                    .formatted(request.getMethod(), request.getRequestURI(), client.getName(X500Principal.RFC2253)));
            throw new DdsException(403, "client is not authorized");
        }
        return true;
    }

    private X500Principal resolve(HttpServletRequest request) {
        try {
            return clientDnResolver.resolve(request);
        } catch (ClientDnResolver.Failure e) {
            LOG.warning(
                    "DDS %s %s refused: %s".formatted(request.getMethod(), request.getRequestURI(), e.getMessage()));
            throw new DdsException(403, "client is not authorized");
        }
    }
}
