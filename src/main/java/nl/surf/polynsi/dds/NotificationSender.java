package nl.surf.polynsi.dds;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import nl.surf.polynsi.dds.types.ContentType;
import nl.surf.polynsi.dds.types.DocumentEventType;
import nl.surf.polynsi.dds.types.NotificationListType;
import nl.surf.polynsi.dds.types.NotificationType;
import nl.surf.polynsi.dds.types.ObjectFactory;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentEvent;
import org.ogf.nsi.grpc.discovery.NotifyRequest;
import org.ogf.nsi.grpc.discovery.NotifyResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ssl.NoSuchSslBundleException;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/*
 * Delivers one DDS notification, which SuPA asks for, to the callback of the subscriber.
 */
@Component
public class NotificationSender {

    private static final Logger LOG = Logger.getLogger(NotificationSender.class.getName());
    // SuPA cancels a Notify after 90 s: connecting and answering together must stay below that.
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration TIMEOUT = Duration.ofSeconds(60);
    private static final ObjectFactory FACTORY = new ObjectFactory();

    // The document types as nsi-dds names them: without the `application/` of the interface types in an NSA document.
    private static final String NSA_TYPE = "vnd.ogf.nsi.nsa.v1+xml";
    private static final String TOPOLOGY_TYPE = "vnd.ogf.nsi.topology.v2+xml";

    private final DdsProperties properties;
    private final CallbackPolicy callbackPolicy;
    private final DdsXml xml;
    private final SslBundles sslBundles;
    private final boolean clientSslRequired;

    public NotificationSender(
            DdsProperties properties,
            CallbackPolicy callbackPolicy,
            DdsXml xml,
            SslBundles sslBundles,
            @Value("${polynsi.soap.client.ssl.required:false}") boolean clientSslRequired) {
        this.properties = properties;
        this.callbackPolicy = callbackPolicy;
        this.xml = xml;
        this.sslBundles = sslBundles;
        this.clientSslRequired = clientSslRequired;
    }

    /*
     * The HTTP status of the callback and its reason phrase, not interpreted: SuPA decides what to do with them.
     * Status 0 means that no HTTP answer came, with the reason in the detail.
     */
    public NotifyResponse send(NotifyRequest request) {
        long started = System.nanoTime();
        NotifyResponse response = post(request);
        LOG.info("DDS notify subscription %s at %s, event %s, documents [%s]: status %d %s (%d ms)"
                .formatted(
                        request.getSubscription().getId(),
                        request.getSubscription().getCallback(),
                        request.getEvent(),
                        request.getDocumentsList().stream()
                                .map(d -> "%s %s %s"
                                        .formatted(d.getType(), d.getId(), DdsTimes.toInstant(d.getVersion())))
                                .collect(Collectors.joining(", ")),
                        response.getHttpStatus(),
                        response.getDetail(),
                        Duration.ofNanos(System.nanoTime() - started).toMillis()));
        return response;
    }

    private NotifyResponse post(NotifyRequest request) {
        String callback = request.getSubscription().getCallback();
        if (!callbackPolicy.allows(callback)) return answer(0, "callback is not allowed");
        try {
            HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(callback))
                    .timeout(TIMEOUT)
                    .header(
                            "Content-Type",
                            contentType(request.getSubscription().getAccept()))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(xml.notifications(notifications(request))))
                    .build();
            try (HttpClient client = client()) {
                int status = client.send(httpRequest, HttpResponse.BodyHandlers.discarding())
                        .statusCode();
                HttpStatus known = HttpStatus.resolve(status);
                return answer(status, known == null ? "" : known.getReasonPhrase());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return answer(0, e.toString());
        } catch (IOException | RuntimeException e) {
            return answer(0, e.toString());
        }
    }

    private static NotifyResponse answer(int status, String detail) {
        return NotifyResponse.newBuilder()
                .setHttpStatus(status)
                .setDetail(detail)
                .build();
    }

    /*
     * The subscriber's `Accept` header names the media type of its notifications. A list or a wildcard names none.
     */
    private static String contentType(String accept) {
        try {
            MediaType type = MediaType.parseMediaType(accept);
            if (!type.isWildcardType() && !type.isWildcardSubtype()) return type.toString();
        } catch (InvalidMediaTypeException e) {
            LOG.fine("subscription accepts %s, which is no single media type".formatted(accept));
        }
        return DdsProperties.MEDIA_TYPE;
    }

    /*
     * The `nsi-soap-client` bundle is looked up on every call, to follow a reloaded certificate, as the SOAP replies do.
     * HttpClient does not follow redirects by default, which is wanted: the callback is the one that was allowed.
     */
    private HttpClient client() {
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT);
        try {
            builder.sslContext(sslBundles.getBundle("nsi-soap-client").createSslContext());
        } catch (NoSuchSslBundleException e) {
            if (clientSslRequired) throw e;
            LOG.warning("DDS notify: SSL Bundle 'nsi-soap-client' not found, sending with default configuration");
        }
        return builder.build();
    }

    private NotificationListType notifications(NotifyRequest request) {
        String id = request.getSubscription().getId();
        NotificationListType list = FACTORY.createNotificationListType();
        list.setProviderId(request.getProviderId());
        list.setId(id);
        list.setHref(properties.subscriptionHref(id));
        Instant discovered = Instant.now();
        request.getDocumentsList().stream()
                .map(document -> notification(document, request.getEvent(), discovered))
                .forEach(list.getNotification()::add);
        return list;
    }

    private NotificationType notification(Document document, DocumentEvent event, Instant discovered) {
        nl.surf.polynsi.dds.types.DocumentType ddsDocument = FACTORY.createDocumentType();
        ddsDocument.setId(document.getId());
        ddsDocument.setNsa(document.getNsa());
        ddsDocument.setType(
                switch (document.getType()) {
                    case DOCUMENT_TYPE_NSA -> NSA_TYPE;
                    case DOCUMENT_TYPE_TOPOLOGY -> TOPOLOGY_TYPE;
                    default -> throw new IllegalArgumentException("unknown document type " + document.getType());
                });
        ddsDocument.setVersion(xml.timestamp(DdsTimes.toInstant(document.getVersion())));
        ddsDocument.setExpires(xml.timestamp(DdsTimes.toInstant(document.getExpires())));
        ddsDocument.setContent(content(document.getContent().toByteArray()));

        NotificationType notification = FACTORY.createNotificationType();
        notification.setDiscovered(xml.timestamp(discovered));
        notification.setEvent(
                switch (event) {
                    case DOCUMENT_EVENT_NEW -> DocumentEventType.NEW;
                    case DOCUMENT_EVENT_UPDATED -> DocumentEventType.UPDATED;
                    default -> throw new IllegalArgumentException("unknown document event " + event);
                });
        notification.setDocument(ddsDocument);
        return notification;
    }

    /*
     * The content as nsi-dds builds it from a polled document: base64 of gzip.
     */
    private static ContentType content(byte[] document) {
        try {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
                gzip.write(document);
            }
            ContentType content = FACTORY.createContentType();
            content.setValue(Base64.getEncoder().encodeToString(compressed.toByteArray()));
            content.setContentType("application/x-gzip");
            content.setContentTransferEncoding("base64");
            return content;
        } catch (IOException e) {
            throw new IllegalStateException("cannot compress document", e);
        }
    }
}
