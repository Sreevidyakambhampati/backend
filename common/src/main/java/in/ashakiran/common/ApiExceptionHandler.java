package in.ashakiran.common;

import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Every error leaves the service in the same JSON shape the frontends understand. */
@RestControllerAdvice
public class ApiExceptionHandler {
  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  public static Map<String, Object> body(HttpStatus status, String message, Map<String, String> fieldErrors) {
    Map<String, Object> b = new LinkedHashMap<>();
    b.put("status", status.value());
    b.put("message", message);
    if (fieldErrors != null && !fieldErrors.isEmpty()) b.put("fieldErrors", fieldErrors);
    return b;
  }

  private static ResponseEntity<Map<String, Object>> respond(HttpStatus s, String m, Map<String, String> f) {
    return ResponseEntity.status(s).body(body(s, m, f));
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<Map<String, Object>> api(ApiException e) {
    return respond(e.getStatus(), e.getMessage(), e.getFieldErrors());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<Map<String, Object>> invalid(MethodArgumentNotValidException e) {
    Map<String, String> f = new LinkedHashMap<>();
    e.getBindingResult().getFieldErrors().forEach((fe) -> f.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
    return respond(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", f);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  ResponseEntity<Map<String, Object>> violations(ConstraintViolationException e) {
    Map<String, String> f = new LinkedHashMap<>();
    e.getConstraintViolations().forEach((v) -> f.putIfAbsent(v.getPropertyPath().toString(), v.getMessage()));
    return respond(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", f);
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
      MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
  ResponseEntity<Map<String, Object>> unreadable(Exception e) {
    return respond(HttpStatus.BAD_REQUEST, "The request could not be read. Check the values and try again.", null);
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ResponseEntity<Map<String, Object>> tooLarge() {
    return respond(HttpStatus.PAYLOAD_TOO_LARGE, "The file is too large.", null);
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<Map<String, Object>> denied() {
    return respond(HttpStatus.FORBIDDEN, "You don't have permission to do this.", null);
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<Map<String, Object>> integrity(DataIntegrityViolationException e) {
    log.warn("Integrity violation: {}", e.getMostSpecificCause().getMessage());
    return respond(HttpStatus.CONFLICT, "This conflicts with an existing record (for example a duplicate URL slug or email).", null);
  }

  @ExceptionHandler(NoResourceFoundException.class)
  ResponseEntity<Map<String, Object>> noResource() {
    return respond(HttpStatus.NOT_FOUND, "Not found.", null);
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  ResponseEntity<Map<String, Object>> method() {
    return respond(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed.", null);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<Map<String, Object>> other(Exception e) {
    log.error("Unhandled error", e);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on the server. Please try again.", null);
  }
}
