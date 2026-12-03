package nl.surf.polynsi.dds;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/*
 * Settings of the NSI DDS provider function, documented in README.md.
 */
@Component
@ConfigurationProperties(prefix = "polynsi.dds")
public class DdsProperties {

    // Media type of the DDS protocol, in requests and answers.
    public static final String MEDIA_TYPE = "application/vnd.ogf.nsi.dds.v1+xml";

    // How long SuPA gets to answer a call. The Jetty threads that wait for it also serve /soap.
    public static final Duration GRPC_DEADLINE = Duration.ofSeconds(10);

    private String path = "/dds";
    private String discoveryPath = "/discovery";
    private String topologyPath = "/topology";
    private String externalBaseUrl;
    private List<String> allowedCallbackPrefixes = List.of();
    private List<String> distinguishedNames = List.of();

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

    // The subscription resources start here, as nsi-dds sees them. Without it the subscription API is off.
    public String getExternalBaseUrl() {
        return externalBaseUrl;
    }

    // A blank value counts as unset. Anything else must be an absolute http(s) URL, or PolyNSI does not start: so the
    // subscription API is on exactly when this is not null, and SubscriptionController is on for the same values.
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
        this.allowedCallbackPrefixes = allowedCallbackPrefixes;
    }

    // Subject DNs of the clients of the DDS endpoints, checked when `authorize-dn-type` is not `no`. Not the DNs of
    // the SOAP clients: those are in `nl.surf.polynsi.client.certificate.distinguished-names`.
    // Set it with indexed properties, one DN per index: Spring splits a plain comma-separated value at every comma,
    // so `CN=a,O=b,C=NL` would become the three DNs `CN=a`, `O=b` and `C=NL`.
    public List<String> getDistinguishedNames() {
        return distinguishedNames;
    }

    public void setDistinguishedNames(List<String> distinguishedNames) {
        this.distinguishedNames = distinguishedNames;
    }
}
