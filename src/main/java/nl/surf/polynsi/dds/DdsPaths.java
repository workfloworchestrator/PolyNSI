package nl.surf.polynsi.dds;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/*
 * Tells whether a request is for a DDS path: the subscription API, the discovery document or the topology document,
 * and anything below them.
 *
 * The match follows the rules of Spring MVC's own handler mapping, so that no request which MVC routes to a DDS
 * controller escapes it: a path parameter (`/topology;x=y`) or an encoded character does not hide the path, as it
 * would from a prefix check on the raw request URI.
 */
@Component
public class DdsPaths {

    private final List<PathPattern> patterns;

    public DdsPaths(DdsProperties properties) {
        PathPatternParser parser = new PathPatternParser();
        this.patterns = Stream.of(properties.getPath(), properties.getDiscoveryPath(), properties.getTopologyPath())
                .map(path -> parser.parse(path + "/**"))
                .toList();
    }

    public boolean matches(HttpServletRequest request) {
        PathContainer path = ServletRequestPathUtils.parse(request).pathWithinApplication();
        return patterns.stream().anyMatch(pattern -> pattern.matches(path));
    }
}
