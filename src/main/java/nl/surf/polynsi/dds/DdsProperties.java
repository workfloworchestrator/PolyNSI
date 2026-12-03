package nl.surf.polynsi.dds;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/*
 * Settings of the NSI DDS provider function, documented in README.md.
 */
@Component
@ConfigurationProperties(prefix = "polynsi.dds")
public class DdsProperties {

    public static final String MEDIA_TYPE = "application/vnd.ogf.nsi.dds.v1+xml";
    public static final MediaType DDS_MEDIA_TYPE = MediaType.parseMediaType(MEDIA_TYPE);

    private String path = "/dds";
    private String discoveryPath = "/discovery";
    private String topologyPath = "/topology";
    private String externalBaseUrl;
    private List<String> allowedCallbackPrefixes = List.of();
    private List<String> distinguishedNames = List.of();
    private Duration grpcDeadline = Duration.ofSeconds(10);

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getDiscoveryPath() {
        return discoveryPath;
    }

    public void setDiscoveryPath(String discoveryPath) {
        this.discoveryPath = discoveryPath;
    }

    public String getTopologyPath() {
        return topologyPath;
    }

    public void setTopologyPath(String topologyPath) {
        this.topologyPath = topologyPath;
    }

    public String getExternalBaseUrl() {
        return externalBaseUrl;
    }

    // Blank is unset, which turns the subscription API off. Anything else must be an absolute http(s) URL, or PolyNSI
    // does not start: so the API is on exactly when this is not null, as SubscriptionController's condition says.
    public void setExternalBaseUrl(String externalBaseUrl) {
        String url = externalBaseUrl == null ? "" : externalBaseUrl.trim();
        if (!url.isEmpty()) requireHttpUrl(url);
        this.externalBaseUrl = url.isEmpty() ? null : url.replaceAll("/+$", "");
    }

    static URI requireHttpUrl(String url) {
        URI uri = URI.create(url);
        if (uri.getHost() == null
                || !List.of("http", "https")
                        .contains(String.valueOf(uri.getScheme()).toLowerCase()))
            throw new IllegalArgumentException("not an absolute http(s) URL: " + url);
        return uri;
    }

    // The one `href` of a subscription, in every answer and every notification: nsi-dds compares them as strings.
    public String subscriptionHref(String id) {
        if (externalBaseUrl == null) throw new IllegalStateException("polynsi.dds.external-base-url is not set");
        return externalBaseUrl + "/subscriptions/" + id;
    }

    public List<String> getAllowedCallbackPrefixes() {
        return allowedCallbackPrefixes;
    }

    public void setAllowedCallbackPrefixes(List<String> allowedCallbackPrefixes) {
        allowedCallbackPrefixes.forEach(DdsProperties::requireHttpUrl);
        this.allowedCallbackPrefixes = allowedCallbackPrefixes;
    }

    // Not the SOAP DNs. One DN per index: a plain comma-separated value is split at every comma (see README).
    public List<String> getDistinguishedNames() {
        return distinguishedNames;
    }

    public void setDistinguishedNames(List<String> distinguishedNames) {
        this.distinguishedNames = distinguishedNames;
    }

    // How long SuPA gets to answer a call: the Jetty thread that waits for it also serves /soap.
    public Duration getGrpcDeadline() {
        return grpcDeadline;
    }

    public void setGrpcDeadline(Duration grpcDeadline) {
        this.grpcDeadline = grpcDeadline;
    }
}
