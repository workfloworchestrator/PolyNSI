package nl.surf.polynsi.dds;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.logging.Logger;
import javax.security.auth.x500.X500Principal;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/*
 * Logs every call on the DDS paths: what was asked, the status, the version of the document or the subscription, and
 * the client DN when DdsAuthorization found one. The version is the one SuPA, nsi-dds and nsi-pce log as well.
 *
 * It runs outside DdsAuthorization, so that it logs a refused call too.
 */
@Component
@Order(DdsRequestLogFilter.ORDER)
public class DdsRequestLogFilter extends OncePerRequestFilter {

    static final int ORDER = 100;

    private static final Logger LOG = Logger.getLogger(DdsRequestLogFilter.class.getName());

    private final DdsPaths paths;

    public DdsRequestLogFilter(DdsPaths paths) {
        this.paths = paths;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !paths.matches(request);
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

    // Set by DdsAuthorization, so only when `authorize-dn-type` is on and the request names its client.
    private static String clientDn(HttpServletRequest request) {
        return request.getAttribute(DdsAuthorization.CLIENT_ATTRIBUTE) instanceof X500Principal client
                ? client.getName(X500Principal.RFC2253)
                : null;
    }
}
