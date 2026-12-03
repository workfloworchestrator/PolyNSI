package nl.surf.polynsi.dds;

import io.grpc.StatusRuntimeException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.logging.Logger;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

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

    @ExceptionHandler(DdsException.class)
    public ResponseEntity<byte[]> handle(DdsException e, HttpServletRequest request) {
        return answer(e.getStatus(), e.getMessage(), request);
    }

    /*
     * SuPA answered with a gRPC error, or not at all. UNIMPLEMENTED is an older SuPA, or one that has the DDS provider
     * function off.
     */
    @ExceptionHandler(StatusRuntimeException.class)
    public ResponseEntity<byte[]> handle(StatusRuntimeException e, HttpServletRequest request) {
        int status =
                switch (e.getStatus().getCode()) {
                    case NOT_FOUND -> 404;
                    case INVALID_ARGUMENT -> 400;
                    case UNIMPLEMENTED, UNAVAILABLE, DEADLINE_EXCEEDED -> 503;
                    default -> 502;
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

    private ResponseEntity<byte[]> answer(int status, String description, HttpServletRequest request) {
        HttpStatus httpStatus = HttpStatus.valueOf(status);
        return ResponseEntity.status(httpStatus)
                .contentType(MediaType.parseMediaType(DdsProperties.MEDIA_TYPE))
                .body(xml.error(status, httpStatus.getReasonPhrase(), description, request.getRequestURI()));
    }
}
