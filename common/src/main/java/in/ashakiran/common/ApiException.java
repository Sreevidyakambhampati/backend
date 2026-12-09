package in.ashakiran.common;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** Business error returned to the client as {"status", "message", "fieldErrors"}. */
public class ApiException extends RuntimeException {
  private final HttpStatus status;
  private final Map<String, String> fieldErrors;

  public ApiException(HttpStatus status, String message) {
    this(status, message, null);
  }

  public ApiException(HttpStatus status, String message, Map<String, String> fieldErrors) {
    super(message);
    this.status = status;
    this.fieldErrors = fieldErrors;
  }

  public HttpStatus getStatus() { return status; }
  public Map<String, String> getFieldErrors() { return fieldErrors; }

  public static ApiException notFound(String what) { return new ApiException(HttpStatus.NOT_FOUND, what + " was not found."); }
  public static ApiException badRequest(String msg) { return new ApiException(HttpStatus.BAD_REQUEST, msg); }
  public static ApiException conflict(String msg) { return new ApiException(HttpStatus.CONFLICT, msg); }
  public static ApiException forbidden(String msg) { return new ApiException(HttpStatus.FORBIDDEN, msg); }
}
