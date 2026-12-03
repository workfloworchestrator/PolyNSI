package nl.surf.polynsi.dds;

import com.google.protobuf.Timestamp;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

final class DdsTimes {

    private DdsTimes() {}

    static Instant toInstant(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }

    /*
     * Whether the client's `If-Modified-Since` is at or after the version. A date that cannot be parsed counts as
     * absent, so the client gets the full answer.
     */
    static boolean notModifiedSince(HttpServletRequest request, Instant version) {
        try {
            long since = request.getDateHeader("If-Modified-Since");
            return since != -1
                    && since >= version.truncatedTo(ChronoUnit.SECONDS).toEpochMilli();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
