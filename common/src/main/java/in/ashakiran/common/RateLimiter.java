package in.ashakiran.common;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;

/**
 * Small in-memory sliding-window limiter for public endpoints (per service instance).
 * For several instances, move this to the gateway or a shared store such as Redis.
 */
public class RateLimiter {
  private final int max;
  private final long windowMs;
  private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

  public RateLimiter(int max, Duration window) {
    this.max = max;
    this.windowMs = window.toMillis();
  }

  public void check(String key, String message) {
    long now = System.currentTimeMillis();
    Deque<Long> q = hits.computeIfAbsent(key, (k) -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && now - q.peekFirst() > windowMs) q.pollFirst();
      if (q.size() >= max) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
      q.addLast(now);
    }
    if (hits.size() > 50_000) hits.clear(); // bound memory
  }

  /**
   * Client address as seen by the outermost trusted proxy. Entries are read from the right, because the
   * left-most X-Forwarded-For values are supplied by the caller and can be forged. TRUSTED_PROXY_HOPS is the
   * number of proxies in front of the service (1 = only the gateway; 2 = load balancer + gateway).
   */
  public static String clientIp(HttpServletRequest req) {
    String f = req.getHeader("X-Forwarded-For");
    if (f == null || f.isBlank()) return req.getRemoteAddr();
    String[] parts = f.split(",");
    int idx = Math.max(0, parts.length - TRUSTED_HOPS);
    return parts[idx].trim();
  }

  private static final int TRUSTED_HOPS = parseHops(System.getenv("TRUSTED_PROXY_HOPS"));

  private static int parseHops(String v) {
    try { return Math.max(1, Integer.parseInt(v == null ? "1" : v.trim())); } catch (NumberFormatException e) { return 1; }
  }
}
