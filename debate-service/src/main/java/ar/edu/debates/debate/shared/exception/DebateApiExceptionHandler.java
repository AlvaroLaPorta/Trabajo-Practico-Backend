package ar.edu.debates.debate.shared.exception;

import ar.edu.debates.common.api.ApiError;
import ar.edu.debates.debate.service.DebateRuleViolationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.net.URI;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class DebateApiExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidBody(MethodArgumentNotValidException exception,
                                         HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return error(HttpStatus.BAD_REQUEST, "La solicitud contiene campos inválidos",
                request, fields);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> invalidParameter(HandlerMethodValidationException exception,
                                              HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Uno o más parámetros son inválidos",
                request, Map.of());
    }

    @ExceptionHandler(DebateNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(DebateNotFoundException exception,
                                      HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(DebateConflictException.class)
    ResponseEntity<ProblemDetail> conflict(DebateConflictException exception,
                                      HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(DebateForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(DebateForbiddenException exception,
                                        HttpServletRequest request) {
        return error(HttpStatus.FORBIDDEN, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(DebateRuleViolationException.class)
    ResponseEntity<ProblemDetail> ruleViolation(DebateRuleViolationException exception,
                                            HttpServletRequest request) {
        return error(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(DebateDependencyException.class)
    ResponseEntity<ProblemDetail> dependencyFailure(DebateDependencyException exception,
                                               HttpServletRequest request) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(),
                request, Map.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> persistenceConflict(DataIntegrityViolationException exception,
                                                 HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "La operación viola una restricción de unicidad",
                request, Map.of());
    }

    @ExceptionHandler({DebateDomainException.class, IllegalArgumentException.class})
    ResponseEntity<ProblemDetail> invalidDomainRequest(RuntimeException exception,
                                                  HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, exception.getMessage(), request, Map.of());
    }

    private static ResponseEntity<ProblemDetail> error(HttpStatus status, String message,
                                                      HttpServletRequest request, Map<String, String> fields) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message == null ? status.getReasonPhrase() : message);
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", status.name());
        String correlationId = request.getHeader("X-Correlation-Id");
        if (correlationId == null || correlationId.isBlank() || correlationId.length() > 128) {
            correlationId = UUID.randomUUID().toString();
        }
        problem.setProperty("correlationId", correlationId);
        if (!fields.isEmpty()) {
            problem.setProperty("fieldErrors", fields);
        }
        var response = ResponseEntity.status(status).header("X-Correlation-Id", correlationId);
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            response.header(HttpHeaders.RETRY_AFTER, "30");
        }
        return response.body(problem);
    }
}
