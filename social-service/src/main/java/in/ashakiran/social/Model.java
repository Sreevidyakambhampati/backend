package in.ashakiran.social;

import in.ashakiran.common.BaseEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonProperty.Access;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.jpa.repository.JpaRepository;

public final class Model {
  private Model() {}

  @Entity
  @Table(name = "social_accounts")
  public static class SocialAccount extends BaseEntity {
    public String platform;
    public String accountName = "";
    public String handle = "";
    public String url = "";
    /** connected | expired | not_connected */
    public String status = "not_connected";
    public Instant connectedAt;

    public interface Repo extends JpaRepository<SocialAccount, String> {}
  }

  @Entity
  @Table(name = "social_posts")
  public static class SocialPost extends BaseEntity {
    public String caption = "";
    public String hashtags = "";
    public String location = "";
    public String link = "";
    public String mediaUrl = "";
    public String mediaTone = "scene";
    public String ratio = "4:5";
    @JdbcTypeCode(SqlTypes.JSON) public List<String> platforms = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON) public Map<String, Map<String, Object>> custom = new LinkedHashMap<>();
    @JdbcTypeCode(SqlTypes.JSON) @JsonProperty(access = Access.READ_ONLY) public Map<String, Map<String, Object>> results = new LinkedHashMap<>();
    /** draft | scheduled | published | partial | failed | awaiting_approval | approved | changes_requested */
    @JsonProperty(access = Access.READ_ONLY) public String status = "draft";
    @JsonProperty(access = Access.READ_ONLY) public String createdBy = "";
    public Instant scheduledAt;
    @JsonProperty(access = Access.READ_ONLY) public Instant sentAt;

    public interface Repo extends JpaRepository<SocialPost, String> {
      List<SocialPost> findByStatusAndScheduledAtBefore(String status, Instant before);
    }
  }
}
