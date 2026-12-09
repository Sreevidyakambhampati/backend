package in.ashakiran.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.time.Instant;

/** Common id + audit timestamps. Field names match the JSON used by the frontends. */
@MappedSuperclass
public abstract class BaseEntity {
  @Id
  @Column(length = 40)
  @JsonProperty(access = JsonProperty.Access.READ_ONLY)
  public String id;

  @JsonProperty(access = JsonProperty.Access.READ_ONLY)
  @Column(updatable = false)
  public Instant createdAt;

  @JsonProperty(access = JsonProperty.Access.READ_ONLY)
  public Instant updatedAt;

  @PrePersist
  void onCreate() {
    Instant now = Instant.now();
    if (createdAt == null) createdAt = now;
    updatedAt = now;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now();
  }
}
