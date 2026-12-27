package agentship.platform.web.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> failure(ApiException problem, HttpServletRequest request) {
        var response = ResponseEntity.status(problem.status()).header(HttpHeaders.CACHE_CONTROL, "no-store");
        if (problem.details().get("retryAfterSeconds") instanceof Number seconds) {
            response.header(HttpHeaders.RETRY_AFTER, seconds.toString());
        }
        return response.body(body(problem, request));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, ServletRequestBindingException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, Object>> invalid(Exception ignored, HttpServletRequest request) {
        return failure(ApiException.invalid(), request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(Exception ignored, HttpServletRequest request) {
        return failure(new ApiException(404, "NOT_FOUND", "The requested content was not found."), request);
    }

    @ExceptionHandler(DataAccessResourceFailureException.class)
    public ResponseEntity<Map<String, Object>> unavailable(Exception ignored, HttpServletRequest request) {
        return failure(new ApiException(503, "TEMPORARILY_UNAVAILABLE", "The platform is temporarily unavailable, please try again later."), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception exception, HttpServletRequest request) {
        LoggerFactory.getLogger(ApiExceptionHandler.class).error("Request {} failed ({})",
                requestId(request), exception.getClass().getSimpleName());
        return failure(new ApiException(500, "INTERNAL_ERROR", "The request cannot be completed at this time."), request);
    }

    public static String requestId(HttpServletRequest request) {
        if (request.getAttribute("requestId") instanceof String id) {
            return id;
        }
        String id = UUID.randomUUID().toString();
        request.setAttribute("requestId", id);
        return id;
    }

    public static Map<String, Object> body(ApiException problem, HttpServletRequest request) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", problem.code());
        error.put("message", problem.getMessage());
        error.put("requestId", requestId(request));
        error.put("retryable", problem.status() == 429 || problem.status() == 503);
        if (!problem.details().isEmpty()) error.put("details", problem.details());
        return Map.of("error", error);
    }
}
