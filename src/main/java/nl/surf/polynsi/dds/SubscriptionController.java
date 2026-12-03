package nl.surf.polynsi.dds;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import nl.surf.polynsi.dds.types.ObjectFactory;
import nl.surf.polynsi.dds.types.SubscriptionRequestType;
import nl.surf.polynsi.dds.types.SubscriptionType;
import org.ogf.nsi.grpc.discovery.AddSubscriptionRequest;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.ListSubscriptionsRequest;
import org.ogf.nsi.grpc.discovery.Subscription;
import org.ogf.nsi.grpc.discovery.SubscriptionIdRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/*
 * The subscription calls nsi-dds makes to a DDS peer. PolyNSI keeps no state: SuPA stores the subscriptions.
 * Only on when `polynsi.dds.external-base-url` is set, because the subscription `href` is built from it.
 */
@RestController
@ConditionalOnExpression("!'${polynsi.dds.external-base-url:}'.trim().isEmpty()")
@RequestMapping("#{@ddsProperties.path}/subscriptions")
public class SubscriptionController {

    private static final Logger LOG = Logger.getLogger(SubscriptionController.class.getName());
    private static final int MAX_REQUEST_SIZE = 64 * 1024;
    private static final MediaType DDS_MEDIA_TYPE = MediaType.parseMediaType(DdsProperties.MEDIA_TYPE);

    private final DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider;
    private final DdsProperties properties;
    private final CallbackPolicy callbackPolicy;
    private final DdsXml xml;

    public SubscriptionController(
            DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider,
            DdsProperties properties,
            CallbackPolicy callbackPolicy,
            DdsXml xml) {
        this.discoveryProvider = discoveryProvider;
        this.properties = properties;
        this.callbackPolicy = callbackPolicy;
        this.xml = xml;
    }

    @PostMapping
    public ResponseEntity<byte[]> create(
            HttpServletRequest request, @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String accept) {
        SubscriptionRequestType subscriptionRequest = xml.parseSubscriptionRequest(readBody(request));
        String requesterId = subscriptionRequest.getRequesterId();
        String callback = subscriptionRequest.getCallback();
        if (requesterId == null || requesterId.isBlank() || callback == null || callback.isBlank())
            throw new DdsException(400, "requesterId and callback are required");
        if (!callbackPolicy.allows(callback)) {
            LOG.warning(
                    "DDS subscription from %s refused: callback %s is not allowed".formatted(requesterId, callback));
            throw new DdsException(403, "callback is not allowed");
        }

        Subscription created = provider()
                .addSubscription(AddSubscriptionRequest.newBuilder()
                        .setRequesterId(requesterId)
                        .setCallback(callback)
                        .setAccept(accept == null || accept.isBlank() ? DdsProperties.MEDIA_TYPE : accept)
                        .build());
        LOG.info("DDS subscription %s created for %s with callback %s"
                .formatted(created.getId(), requesterId, callback));
        SubscriptionType subscription = toXml(created);
        return ResponseEntity.created(URI.create(subscription.getHref()))
                .lastModified(DdsTimes.toInstant(created.getLastModified()))
                .contentType(DDS_MEDIA_TYPE)
                .body(xml.subscription(subscription));
    }

    @GetMapping
    public ResponseEntity<byte[]> list(@RequestParam(required = false) String requesterId) {
        if (requesterId == null || requesterId.isBlank()) throw new DdsException(400, "requesterId is required");
        var subscriptions = provider()
                .listSubscriptions(ListSubscriptionsRequest.newBuilder()
                        .setRequesterId(requesterId)
                        .build())
                .getSubscriptionsList()
                .stream()
                .map(this::toXml)
                .toList();
        return ResponseEntity.ok().contentType(DDS_MEDIA_TYPE).body(xml.subscriptions(subscriptions));
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> get(@PathVariable String id, HttpServletRequest request) {
        Subscription subscription = provider().getSubscription(idRequest(id));
        Instant lastModified = DdsTimes.toInstant(subscription.getLastModified());
        if (DdsTimes.notModifiedSince(request, lastModified))
            return ResponseEntity.status(304).lastModified(lastModified).build();
        return ResponseEntity.ok()
                .lastModified(lastModified)
                .contentType(DDS_MEDIA_TYPE)
                .body(xml.subscription(toXml(subscription)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        provider().deleteSubscription(idRequest(id));
        return ResponseEntity.noContent().build();
    }

    private DiscoveryProviderGrpc.DiscoveryProviderBlockingStub provider() {
        return discoveryProvider.withDeadlineAfter(DdsProperties.GRPC_DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static SubscriptionIdRequest idRequest(String id) {
        return SubscriptionIdRequest.newBuilder().setId(id).build();
    }

    private SubscriptionType toXml(Subscription subscription) {
        SubscriptionType result = new ObjectFactory().createSubscriptionType();
        result.setId(subscription.getId());
        result.setHref(properties.subscriptionHref(subscription.getId()));
        result.setVersion(xml.timestamp(DdsTimes.toInstant(subscription.getLastModified())));
        result.setRequesterId(subscription.getRequesterId());
        result.setCallback(subscription.getCallback());
        return result;
    }

    /*
     * The request body is inflated when nsi-dds sends it gzip-compressed, and cut off at MAX_REQUEST_SIZE.
     */
    private static byte[] readBody(HttpServletRequest request) {
        try {
            InputStream in = request.getInputStream();
            if ("gzip".equalsIgnoreCase(request.getHeader(HttpHeaders.CONTENT_ENCODING))) in = new GZIPInputStream(in);
            byte[] body = in.readNBytes(MAX_REQUEST_SIZE + 1);
            if (body.length > MAX_REQUEST_SIZE) throw new DdsException(413, "request body is too large");
            return body;
        } catch (IOException e) {
            throw new DdsException(400, "cannot read request body: " + e.getMessage());
        }
    }
}
