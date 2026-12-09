package in.ashakiran.auth;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.Ids;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
  private static final Logger log = LoggerFactory.getLogger(AuthService.class);
  private static final int MAX_FAILURES = 5;
  private static final Duration LOCK = Duration.ofMinutes(15);

  private final AdminUser.Repo users;
  private final PasswordToken.Repo tokens;
  private final TokenService tokenService;
  private final ObjectProvider<JavaMailSender> mail;
  private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);
  private final String adminAppUrl;
  private final String issuer;
  private final String mailFrom;
  private final String mailHost;
  /** Admin two-step verification (TOTP). Off for now (ADMIN_MFA_ENABLED=false); set true to require it again. */
  private final boolean mfaEnabled;
  /** Compared against when the email is unknown, so response time does not reveal which accounts exist. */
  private final String dummyHash;

  public AuthService(AdminUser.Repo users, PasswordToken.Repo tokens, TokenService tokenService, ObjectProvider<JavaMailSender> mail,
      @Value("${app.admin-app-url}") String adminAppUrl, @Value("${app.totp-issuer:Asha Kiran Admin}") String issuer,
      @Value("${app.mail-from:no-reply@localhost}") String mailFrom, @Value("${spring.mail.host:}") String mailHost,
      @Value("${app.admin-mfa-enabled:false}") boolean mfaEnabled) {
    this.users = users;
    this.tokens = tokens;
    this.tokenService = tokenService;
    this.mail = mail;
    this.adminAppUrl = adminAppUrl.replaceAll("/+$", "");
    this.issuer = issuer;
    this.mailFrom = mailFrom;
    this.mailHost = mailHost;
    this.mfaEnabled = mfaEnabled;
    this.dummyHash = bcrypt.encode("not-a-real-password-" + System.nanoTime());
  }

  public String hash(String password) { return bcrypt.encode(password); }

  public static void checkPasswordStrength(String p) {
    if (p == null || p.length() < 10) throw new ApiException(HttpStatus.BAD_REQUEST, "Use at least 10 characters.", Map.of("password", "Use at least 10 characters."));
    if (!p.matches(".*[A-Za-z].*") || !p.matches(".*\\d.*")) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "Use letters and numbers.", Map.of("password", "Use letters and numbers."));
    }
  }

  public boolean mfaEnabled() { return mfaEnabled; }

  /**
   * Step 1: email + password (BCrypt), with per-account lockout. When admin MFA is off, this signs the user in directly;
   * when it is on, it ends in an MFA challenge and first-time users get an authenticator set-up key.
   */
  @Transactional
  public Map<String, Object> login(String email, String password) {
    AdminUser u = users.findByEmailIgnoreCase(email == null ? "" : email.trim()).orElse(null);
    if (u == null || u.passwordHash == null) {
      bcrypt.matches(password == null ? "" : password, dummyHash);
      throw invalidCredentials();
    }
    if (u.lockedUntil != null && u.lockedUntil.isAfter(Instant.now())) {
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed attempts. Try again in 15 minutes.");
    }
    if (!bcrypt.matches(password == null ? "" : password, u.passwordHash)) {
      registerFailure(u);
      throw invalidCredentials();
    }
    if ("disabled".equals(u.status)) throw new ApiException(HttpStatus.FORBIDDEN, "This account is disabled. Contact a Super Admin.");
    if (!mfaEnabled) return completeSignIn(u);

    Map<String, Object> res = new LinkedHashMap<>();
    res.put("mfaRequired", true);
    res.put("mfaToken", tokenService.mfaToken(u));
    if (!u.totpConfirmed) {
      if (u.totpSecret == null) u.totpSecret = Totp.newSecret();
      users.save(u);
      res.put("mfaSetup", Map.of("secret", u.totpSecret, "otpauthUri", Totp.otpauthUri(issuer, u.email, u.totpSecret)));
    }
    return res;
  }

  /** Step 2: authenticator code. Returns the access token and user. */
  @Transactional
  public Map<String, Object> verifyMfa(String mfaToken, String code) {
    if (!mfaEnabled) throw ApiException.badRequest("Two-step verification is not enabled. Sign in with your email and password.");
    AdminUser u = users.findById(tokenService.verifyMfaToken(mfaToken)).orElseThrow(this::invalidCredentials);
    if (u.lockedUntil != null && u.lockedUntil.isAfter(Instant.now())) {
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed attempts. Try again in 15 minutes.");
    }
    if ("disabled".equals(u.status) || u.totpSecret == null) throw invalidCredentials();
    long step = Totp.verify(u.totpSecret, code == null ? "" : code.trim(), u.lastTotpStep);
    if (step < 0) {
      registerFailure(u);
      throw new ApiException(HttpStatus.UNAUTHORIZED, "That code is not correct. Check your authenticator app and try again.");
    }
    u.lastTotpStep = step;
    u.totpConfirmed = true;
    return completeSignIn(u);
  }

  /** Clears the failure counter, marks the account active and issues the access token. */
  private Map<String, Object> completeSignIn(AdminUser u) {
    u.failedAttempts = 0;
    u.lockedUntil = null;
    u.lastActive = Instant.now();
    if ("invited".equals(u.status)) u.status = "active";
    users.save(u);

    Map<String, Object> res = new LinkedHashMap<>();
    res.put("accessToken", tokenService.accessToken(u));
    res.put("expiresIn", tokenService.accessTtlSeconds());
    res.put("user", publicUser(u));
    return res;
  }

  public static Map<String, Object> publicUser(AdminUser u) {
    return Map.of("id", u.id, "name", u.name, "email", u.email, "role", u.role);
  }

  /** Always succeeds from the caller's point of view, so it cannot be used to discover accounts. */
  @Transactional
  public void forgotPassword(String email) {
    users.findByEmailIgnoreCase(email == null ? "" : email.trim())
        .filter((u) -> !"disabled".equals(u.status))
        .ifPresent((u) -> {
          String link = createLink(u, "reset", Duration.ofMinutes(30));
          deliver(u.email, "Reset your Asha Kiran admin password",
              "Use this link within 30 minutes to choose a new password:\n\n" + link + "\n\nIf you didn't ask for this, ignore this email.", link);
        });
  }

  /** Creates a 72-hour invitation link for a new admin (the Super Admin shares it if email is not configured). */
  @Transactional
  public String inviteLink(AdminUser u) {
    String link = createLink(u, "invite", Duration.ofHours(72));
    deliver(u.email, "You're invited to the Asha Kiran admin console",
        "Set your password with this link (valid for 72 hours):\n\n" + link + "\n\nYou'll then add the account to an authenticator app.", link);
    return link;
  }

  @Transactional
  public void resetPassword(String token, String password) {
    checkPasswordStrength(password);
    PasswordToken t = tokens.findByTokenHash(sha256(token == null ? "" : token))
        .filter((x) -> x.usedAt == null && x.expiresAt.isAfter(Instant.now()))
        .orElseThrow(() -> ApiException.badRequest("This link is invalid or has expired. Ask for a new one."));
    AdminUser u = users.findById(t.userId).orElseThrow(() -> ApiException.badRequest("This link is invalid or has expired."));
    u.passwordHash = hash(password);
    u.failedAttempts = 0;
    u.lockedUntil = null;
    users.save(u);
    t.usedAt = Instant.now();
    tokens.save(t);
  }

  private String createLink(AdminUser u, String purpose, Duration ttl) {
    String raw = Ids.randomSecret(24).replaceAll("[^A-Za-z0-9]", "x") + Ids.newId("t").substring(2);
    PasswordToken t = new PasswordToken();
    t.id = Ids.newId("pt");
    t.userId = u.id;
    t.tokenHash = sha256(raw);
    t.purpose = purpose;
    t.expiresAt = Instant.now().plus(ttl);
    tokens.save(t);
    return adminAppUrl + "/reset-password?token=" + raw + (purpose.equals("invite") ? "&invite=1" : "");
  }

  private void deliver(String to, String subject, String text, String link) {
    JavaMailSender sender = mail.getIfAvailable();
    if (sender != null && !mailHost.isBlank()) {
      try {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(mailFrom);
        m.setTo(to);
        m.setSubject(subject);
        m.setText(text);
        sender.send(m);
        return;
      } catch (Exception e) {
        log.warn("Email to {} failed: {}", to, e.getMessage());
      }
    }
    // Development fallback: no SMTP configured. The link is only written to this service's log.
    log.info("[DEV] Email not configured. {} -> {} : {}", subject, to, link);
  }

  private void registerFailure(AdminUser u) {
    u.failedAttempts++;
    if (u.failedAttempts >= MAX_FAILURES) {
      u.lockedUntil = Instant.now().plus(LOCK);
      u.failedAttempts = 0;
    }
    users.save(u);
  }

  private ApiException invalidCredentials() {
    return new ApiException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect.");
  }

  static String sha256(String s) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
