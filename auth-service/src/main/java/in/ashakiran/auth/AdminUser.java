package in.ashakiran.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import in.ashakiran.common.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

@Entity
@Table(name = "admin_users")
public class AdminUser extends BaseEntity {
  public String name;
  public String email;
  public String role;     // super_admin | publisher | editor | agent
  public String status;   // invited | active | disabled
  public Instant lastActive;

  @JsonIgnore public String passwordHash;
  @JsonIgnore public String totpSecret;
  @JsonIgnore public boolean totpConfirmed;
  @JsonIgnore public long lastTotpStep;
  @JsonIgnore public int failedAttempts;
  @JsonIgnore public Instant lockedUntil;

  @JsonProperty("twoFactor")
  public boolean twoFactor() { return totpConfirmed; }

  public interface Repo extends JpaRepository<AdminUser, String> {
    Optional<AdminUser> findByEmailIgnoreCase(String email);
    long countByRoleAndStatus(String role, String status);
  }
}
