package in.ashakiran.auth;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.common.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {
  private final AuthService auth;
  private final AdminUser.Repo users;
  private final RateLimiter ipLimiter = new RateLimiter(30, Duration.ofMinutes(10));

  public AuthController(AuthService auth, AdminUser.Repo users) {
    this.auth = auth;
    this.users = users;
  }

  public record LoginBody(@NotBlank String email, @NotBlank String password) {}
  public record MfaBody(@NotBlank String mfaToken, @NotBlank String code) {}
  public record EmailBody(String email) {}
  public record ResetBody(@NotBlank String token, @NotBlank String password) {}

  @PostMapping("/login")
  public Map<String, Object> login(@Valid @RequestBody LoginBody b, HttpServletRequest req) {
    ipLimiter.check("login:" + RateLimiter.clientIp(req), "Too many sign-in attempts. Please wait a few minutes.");
    return auth.login(b.email(), b.password());
  }

  @PostMapping("/mfa/verify")
  public Map<String, Object> verify(@Valid @RequestBody MfaBody b, HttpServletRequest req) {
    ipLimiter.check("mfa:" + RateLimiter.clientIp(req), "Too many attempts. Please wait a few minutes.");
    return auth.verifyMfa(b.mfaToken(), b.code());
  }

  @PostMapping("/forgot-password")
  public ResponseEntity<Void> forgot(@RequestBody EmailBody b, HttpServletRequest req) {
    ipLimiter.check("forgot:" + RateLimiter.clientIp(req), "Too many requests. Please wait a few minutes.");
    auth.forgotPassword(b.email());
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/reset-password")
  public ResponseEntity<Void> reset(@Valid @RequestBody ResetBody b, HttpServletRequest req) {
    ipLimiter.check("reset:" + RateLimiter.clientIp(req), "Too many requests. Please wait a few minutes.");
    auth.resetPassword(b.token(), b.password());
    return ResponseEntity.noContent().build();
  }

  /** Tells the admin app whether to show the two-step verification screens (no secrets). */
  @GetMapping("/config")
  public Map<String, Object> config() {
    return Map.of("mfaEnabled", auth.mfaEnabled());
  }

  /** Tokens are stateless; the client discards its token. Kept for a future server-side denylist. */
  @PostMapping("/logout")
  public ResponseEntity<Void> logout() {
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/me")
  public Map<String, Object> me() {
    AdminUser u = users.findById(CurrentUser.id()).orElseThrow(() -> ApiException.notFound("Account"));
    return AuthService.publicUser(u);
  }
}
