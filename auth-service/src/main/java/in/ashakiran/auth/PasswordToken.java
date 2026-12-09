package in.ashakiran.auth;

import in.ashakiran.common.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** One-time link for invitations and password resets. Only the SHA-256 hash of the token is stored. */
@Entity
@Table(name = "password_tokens")
public class PasswordToken extends BaseEntity {
  public String userId;
  public String tokenHash;
  public String purpose; // invite | reset
  public Instant expiresAt;
  public Instant usedAt;

  public interface Repo extends JpaRepository<PasswordToken, String> {
    Optional<PasswordToken> findByTokenHash(String hash);
  }
}
