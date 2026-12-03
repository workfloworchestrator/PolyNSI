package nl.surf.polynsi.dds;

import com.google.protobuf.ByteString;
import com.google.protobuf.Timestamp;
import java.time.Instant;
import org.ogf.nsi.grpc.discovery.Document;
import org.ogf.nsi.grpc.discovery.DocumentType;

/*
 * What the DDS tests share: the messages that SuPA sends.
 */
final class DdsTestData {

    static final Instant VERSION = Instant.parse("2026-12-03T13:44:27Z");
    static final String ID = "0c3f7a52-39e4-4b1c-9d6e-5b1a7a0d2f10";

    private DdsTestData() {}

    static Timestamp timestamp(Instant instant) {
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    static Document topologyDocument(ByteString content) {
        return Document.newBuilder()
                .setType(DocumentType.DOCUMENT_TYPE_TOPOLOGY)
                .setId("urn:ogf:network:example.org:2026")
                .setNsa("urn:ogf:network:example.org:2026:nsa:supa")
                .setVersion(timestamp(VERSION))
                .setExpires(timestamp(VERSION.plusSeconds(7 * 86400)))
                .setContent(content)
                .build();
    }
}
