package nl.surf.polynsi.dds;

import com.google.protobuf.Timestamp;
import java.time.Instant;

final class DdsTimes {

    private DdsTimes() {}

    static Instant toInstant(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }
}
