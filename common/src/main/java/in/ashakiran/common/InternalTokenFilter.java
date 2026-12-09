package in.ashakiran.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Service-to-service calls use /internal/** with the shared INTERNAL_TOKEN header.
 * The gateway never routes /internal/**, so these endpoints are not reachable from browsers.
 */
@Component
public class InternalTokenFilter extends OncePerRequestFilter {
  public static final String HEADER = "X-Internal-Token";
  private final byte[] token;
  private final ObjectMapper mapper;

  public InternalTokenFilter(@Value("${app.internal-token}") String token, ObjectMapper mapper) {
    if (token == null || token.length() < 24) throw new IllegalStateException("INTERNAL_TOKEN must be set and at least 24 characters long.");
    this.token = token.getBytes(StandardCharsets.UTF_8);
    this.mapper = mapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith("/internal/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
    String given = req.getHeader(HEADER);
    if (given == null || !MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8))) {
      SecurityConfig.write(res, mapper, HttpStatus.FORBIDDEN, "Forbidden.");
      return;
    }
    chain.doFilter(req, res);
  }
}
