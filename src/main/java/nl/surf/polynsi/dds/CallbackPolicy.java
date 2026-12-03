package nl.surf.polynsi.dds;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/*
 * Decides to which callbacks PolyNSI may POST with its client certificate: only those under one of the
 * configured prefixes. Without prefixes no callback is allowed.
 *
 * A prefix covers a callback with the same scheme, host and port, and a path at or below the prefix path.
 * A plain string prefix would let `https://dds.example.org@evil.example/` and `https://dds.example.org.evil.example/`
 * through a prefix `https://dds.example.org`.
 */
@Component
public class CallbackPolicy {

    private final List<URI> prefixes;
    private final boolean sslRequired;

    public CallbackPolicy(
            DdsProperties properties, @Value("${polynsi.soap.client.ssl.required:false}") boolean sslRequired) {
        this.prefixes = properties.getAllowedCallbackPrefixes().stream()
                .map(DdsProperties::requireHttpUrl)
                .toList();
        this.sslRequired = sslRequired;
    }

    public boolean allows(String callback) {
        try {
            URI uri = new URI(callback);
            return isPlainHttpUrl(uri) && prefixes.stream().anyMatch(prefix -> covers(prefix, uri));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private boolean isPlainHttpUrl(URI uri) {
        String scheme = String.valueOf(uri.getScheme()).toLowerCase();
        boolean schemeAllowed = scheme.equals("https") || (scheme.equals("http") && !sslRequired);
        return schemeAllowed
                && uri.getHost() != null
                && uri.getUserInfo() == null
                && Arrays.stream(path(uri).split("/"))
                        .noneMatch(segment -> segment.equals(".") || segment.equals(".."));
    }

    private static boolean covers(URI prefix, URI uri) {
        String base = path(prefix);
        String path = path(uri);
        boolean pathCovered =
                base.endsWith("/") ? path.startsWith(base) : path.equals(base) || path.startsWith(base + "/");
        return prefix.getScheme().equalsIgnoreCase(uri.getScheme())
                && prefix.getHost().equalsIgnoreCase(uri.getHost())
                && port(prefix) == port(uri)
                && pathCovered;
    }

    private static String path(URI uri) {
        String path = uri.getPath();
        return path == null || path.isEmpty() ? "/" : path;
    }

    private static int port(URI uri) {
        return uri.getPort() != -1 ? uri.getPort() : uri.getScheme().equalsIgnoreCase("https") ? 443 : 80;
    }
}
