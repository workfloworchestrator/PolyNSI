package nl.surf.polynsi.dds;

import io.grpc.StatusRuntimeException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.logging.Logger;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/*
 * Answers a failed DDS request with an HTTP error status and an `error` element.
 */
@RestControllerAdvice(basePackageClasses = DdsExceptionHandler.class)
public class DdsExceptionHandler {

    private static final Logger LOG = Logger.getLogger(DdsExceptionHandler.class.getName());

    private final DdsXml xml;

    public DdsExceptionHandler(DdsXml xml) {
        this.xml = xml;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<byte[]> handle(ResponseStatusException e, HttpServletRequest request) {
        return answer(HttpStatus.valueOf(e.getStatusCode().value()), e.getReason(), request);
    }

    /*
     * SuPA answered with a gRPC error, or not at all. UNIMPLEMENTED is an older SuPA, or one that has the DDS provider
     * function off.
     */
    @ExceptionHandler(StatusRuntimeException.class)
    public ResponseEntity<byte[]> handle(StatusRuntimeException e, HttpServletRequest request) {
        HttpStatus status =
                switch (e.getStatus().getCode()) {
                    case NOT_FOUND -> HttpStatus.NOT_FOUND;
                    case INVALID_ARGUMENT -> HttpStatus.BAD_REQUEST;
                    case UNIMPLEMENTED, UNAVAILABLE, DEADLINE_EXCEEDED -> HttpStatus.SERVICE_UNAVAILABLE;
                    default -> HttpStatus.BAD_GATEWAY;
                };
        String answer = "SuPA answered " + e.getStatus().getCode();
        LOG.warning("DDS %s %s: %s%s"
                .formatted(
                        request.getMethod(),
                        request.getRequestURI(),
                        answer,
                        e.getStatus().getDescription() == null
                                ? ""
                                : ": " + e.getStatus().getDescription()));
        return answer(status, answer, request);
    }

    private ResponseEntity<byte[]> answer(HttpStatus status, String description, HttpServletRequest request) {
        return ResponseEntity.status(status)
                .contentType(DdsProperties.DDS_MEDIA_TYPE)
                .body(xml.error(status, description, request.getRequestURI()));
    }
}
