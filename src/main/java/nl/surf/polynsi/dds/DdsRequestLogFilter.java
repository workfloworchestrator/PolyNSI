package nl.surf.polynsi.dds;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.logging.Logger;
import nl.surf.polynsi.AuthorizeDnType;
import nl.surf.polynsi.ClientCertificateProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/*
 * Logs every call on the DDS paths: what was asked, the status, the version of the document or the subscription, and
 * the client DN when a proxy passed it on. The version is the one SuPA, nsi-dds and nsi-pce log as well.
 */
@Component
public class DdsRequestLogFilter extends OncePerRequestFilter {

    private static final Logger LOG = Logger.getLogger(DdsRequestLogFilter.class.getName());

    private final List<String> paths;
    private final ClientCertificateProperties clientCertificateProperties;

    public DdsRequestLogFilter(DdsProperties properties, ClientCertificateProperties clientCertificateProperties) {
        this.paths = List.of(properties.getPath(), properties.getDiscoveryPath(), properties.getTopologyPath());
        this.clientCertificateProperties = clientCertificateProperties;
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

    // Known only when the proxy passes the subject DN in the header that PolyNSI is configured to read.
    private String clientDn(HttpServletRequest request) {
        AuthorizeDnType type = clientCertificateProperties.getAuthorizeDnType();
        boolean subjectDn = type == AuthorizeDnType.NGINX_TLS_CLIENT_SUBJECT_DN
                || type == AuthorizeDnType.TRAEFIK_TLS_CLIENT_SUBJECT_DN;
        return subjectDn ? request.getHeader(clientCertificateProperties.getTlsClientAuthNHeader()) : null;
    }
}
