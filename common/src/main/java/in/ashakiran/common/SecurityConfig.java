package in.ashakiran.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Stateless JWT security shared by every servlet service.
 * Tokens are issued by auth-service and signed with JWT_SECRET (HS256). Only tokens with typ=access are accepted.
 * Public paths are open; /internal/** is guarded by the internal service token; everything else needs a valid token.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {
  public static final String ISSUER = "ashakiran-auth";

  @Bean
  public SecretKey jwtSigningKey(@Value("${app.jwt.secret}") String secret) {
    if (secret == null || secret.length() < 32) {
      throw new IllegalStateException("JWT_SECRET must be set and at least 32 characters long.");
    }
    return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
  }

  @Bean
  @ConditionalOnMissingBean
  public JwtDecoder jwtDecoder(SecretKey key) {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(ISSUER),
        (jwt) -> "access".equals(jwt.getClaimAsString("typ"))
            ? OAuth2TokenValidatorResult.success()
            : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Not an access token", null))));
    return decoder;
  }

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http, InternalTokenFilter internalTokenFilter, ObjectMapper mapper) throws Exception {
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter((jwt) -> {
      String role = jwt.getClaimAsString("role");
      return role == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + role));
    });

    http.csrf((c) -> c.disable())
        .cors((c) -> c.disable()) // CORS is handled once, at the gateway
        .sessionManagement((s) -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests((a) -> a
            .requestMatchers("/auth/me").authenticated()
            .requestMatchers("/public/**", "/auth/**", "/files/**", "/internal/**", "/actuator/health/**", "/actuator/health", "/error").permitAll()
            .anyRequest().authenticated())
        .oauth2ResourceServer((o) -> o
            .jwt((j) -> j.jwtAuthenticationConverter(converter))
            .authenticationEntryPoint((req, res, ex) -> write(res, mapper, HttpStatus.UNAUTHORIZED, "Your session has expired. Please sign in again.")))
        .exceptionHandling((e) -> e
            .authenticationEntryPoint((req, res, ex) -> write(res, mapper, HttpStatus.UNAUTHORIZED, "Please sign in."))
            .accessDeniedHandler((req, res, ex) -> write(res, mapper, HttpStatus.FORBIDDEN, "You don't have permission to do this.")))
        .addFilterBefore(internalTokenFilter, BearerTokenAuthenticationFilter.class);
    return http.build();
  }

  static void write(jakarta.servlet.http.HttpServletResponse res, ObjectMapper mapper, HttpStatus status, String message) throws java.io.IOException {
    res.setStatus(status.value());
    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
    mapper.writeValue(res.getOutputStream(), ApiExceptionHandler.body(status, message, null));
  }
}
