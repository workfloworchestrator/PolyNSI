package nl.surf.polynsi.dds;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.logging.Logger;
import javax.security.auth.x500.X500Principal;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import nl.surf.polynsi.ClientDnResolver;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/*
 * Logs every call on the DDS paths: what was asked, the status, the version of the document or the subscription, and
 * the client DN when `authorize-dn-type` finds one. The version is the one SuPA, nsi-dds and nsi-pce log as well.
 */
@Component
public class DdsRequestLogFilter extends OncePerRequestFilter {

    private static final Logger LOG = Logger.getLogger(DdsRequestLogFilter.class.getName());

    private final List<String> paths;
    private final ClientCertificateProperties clientCertificateProperties;
    private final ClientDnResolver clientDnResolver;

    public DdsRequestLogFilter(DdsProperties properties, ClientCertificateProperties clientCertificateProperties) {
        this.paths = List.of(properties.getPath(), properties.getDiscoveryPath(), properties.getTopologyPath());
        this.clientCertificateProperties = clientCertificateProperties;
        this.clientDnResolver = new ClientDnResolver(clientCertificateProperties);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return paths.stream().noneMatch(path -> uri.equals(path) || uri.startsWith(path + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        // The container sets 500 only after the exception has left the filter.
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } finally {
            String query = request.getQueryString();
            LOG.info("DDS %s %s%s: status %d%s%s%s (%d ms)"
                    .formatted(
                            request.getMethod(),
                            request.getRequestURI(),
                            query == null ? "" : "?" + query,
                            status,
                            detail("version", response.getHeader(HttpHeaders.LAST_MODIFIED)),
                            detail("location", response.getHeader(HttpHeaders.LOCATION)),
                            detail("client", clientDn(request)),
                            Duration.ofNanos(System.nanoTime() - started).toMillis()));
        }
    }

    private static String detail(String name, String value) {
        return value == null ? "" : ", %s %s".formatted(name, value);
    }

    // Known when `authorize-dn-type` says where to find it and the request has it.
    private String clientDn(HttpServletRequest request) {
        if (clientCertificateProperties.getAuthorizeDnType() == AuthorizeDnType.NO) return null;
        try {
            return clientDnResolver.resolve(request).getName(X500Principal.RFC2253);
        } catch (ClientDnResolver.Failure e) {
            return null;
        }
    }
}
