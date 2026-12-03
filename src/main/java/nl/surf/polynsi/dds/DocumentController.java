package nl.surf.polynsi.dds;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentType;
import org.ogf.nsi.grpc.discovery.GetDocumentRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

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
    public ResponseEntity<byte[]> discovery(WebRequest request) {
        return document(DocumentType.DOCUMENT_TYPE_NSA, request);
    }

    @GetMapping("#{@ddsProperties.topologyPath}")
    public ResponseEntity<byte[]> topology(WebRequest request) {
        return document(DocumentType.DOCUMENT_TYPE_TOPOLOGY, request);
    }

    private ResponseEntity<byte[]> document(DocumentType type, WebRequest request) {
        Document document;
        try {
            document = discoveryProvider.getDocument(
                    GetDocumentRequest.newBuilder().setType(type).build());
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() != Status.Code.NOT_FOUND) throw e;
            // SuPA has not stored the document yet: ask again soon, as SuPA's own endpoint does.
            return ResponseEntity.status(503)
                    .header(HttpHeaders.RETRY_AFTER, "5")
                    .build();
        }
        // Answers 304 with Last-Modified when the client has this version, and sets Last-Modified for the 200
        // otherwise.
        if (request.checkNotModified(DdsTimes.toInstant(document.getVersion()).toEpochMilli())) return null;
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_XML)
                .body(document.getContent().toByteArray());
    }
}
