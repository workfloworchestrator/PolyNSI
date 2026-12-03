package nl.surf.polynsi.dds;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentType;
import org.ogf.nsi.grpc.discovery.GetDocumentRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/*
 * Serves SuPA's discovery and topology documents, the same as SuPA's own endpoints do, for the peers that poll them.
 */
@RestController
public class DocumentController {

    private final DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider;

    public DocumentController(DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider) {
        this.discoveryProvider = discoveryProvider;
    }

    @GetMapping("#{@ddsProperties.discoveryPath}")
    public ResponseEntity<byte[]> discovery(HttpServletRequest request) {
        return document(DocumentType.DOCUMENT_TYPE_NSA, request);
    }

    @GetMapping("#{@ddsProperties.topologyPath}")
    public ResponseEntity<byte[]> topology(HttpServletRequest request) {
        return document(DocumentType.DOCUMENT_TYPE_TOPOLOGY, request);
    }

    private ResponseEntity<byte[]> document(DocumentType type, HttpServletRequest request) {
        Document document;
        try {
            document = discoveryProvider
                    .withDeadlineAfter(DdsProperties.GRPC_DEADLINE.toMillis(), TimeUnit.MILLISECONDS)
                    .getDocument(GetDocumentRequest.newBuilder().setType(type).build());
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() != Status.Code.NOT_FOUND) throw e;
            // SuPA has not stored the document yet: ask again soon, as SuPA's own endpoint does.
            return ResponseEntity.status(503)
                    .header(HttpHeaders.RETRY_AFTER, "5")
                    .build();
        }
        Instant version = DdsTimes.toInstant(document.getVersion());
        if (DdsTimes.notModifiedSince(request, version))
            return ResponseEntity.status(304).lastModified(version).build();
        return ResponseEntity.ok()
                .lastModified(version)
                .contentType(MediaType.APPLICATION_XML)
                .body(document.getContent().toByteArray());
    }
}
