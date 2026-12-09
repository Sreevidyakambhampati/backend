package in.ashakiran.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import in.ashakiran.common.ApiException;
import in.ashakiran.common.SecurityConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/** Issues signed access tokens and short-lived MFA challenge tokens. */
@Service
public class TokenService {
  private final JwtEncoder encoder;
  private final NimbusJwtDecoder mfaDecoder;
  private final Duration accessTtl;

  public TokenService(SecretKey key, @Value("${app.jwt.ttl-minutes:480}") long ttlMinutes) {
    this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
    this.mfaDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    this.mfaDecoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(SecurityConfig.ISSUER));
    this.accessTtl = Duration.ofMinutes(ttlMinutes);
  }

  public long accessTtlSeconds() { return accessTtl.toSeconds(); }

  public String accessToken(AdminUser u) {
    return encode(u.id, accessTtl, Map.of("typ", "access", "name", u.name, "email", u.email, "role", u.role));
  }

  public String mfaToken(AdminUser u) {
    return encode(u.id, Duration.ofMinutes(5), Map.of("typ", "mfa"));
  }

  /** Returns the user id from a valid MFA challenge token. */
  public String verifyMfaToken(String token) {
    try {
      Jwt jwt = mfaDecoder.decode(token);
      if (!"mfa".equals(jwt.getClaimAsString("typ"))) throw new JwtException("wrong type");
      return jwt.getSubject();
    } catch (JwtException e) {
      throw new ApiException(HttpStatus.UNAUTHORIZED, "This sign-in attempt has expired. Please sign in again.");
    }
  }

  private String encode(String subject, Duration ttl, Map<String, Object> claims) {
    Instant now = Instant.now();
    JwtClaimsSet.Builder b = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject(subject).issuedAt(now).expiresAt(now.plus(ttl));
    claims.forEach(b::claim);
    return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), b.build())).getTokenValue();
  }
}
