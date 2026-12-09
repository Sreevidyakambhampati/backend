package in.ashakiran.content;

import in.ashakiran.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.jpa.repository.JpaRepository;

/** Website content entities. JSON property names are exactly the ones used by both frontends. */
public final class Model {
  private Model() {}

  static final String URL = "^$|^(https?://|/).{0,590}$";
  static final String TIME = "^$|^([01]\\d|2[0-3]):[0-5]\\d$";

  @Entity
  @Table(name = "events")
  public static class Event extends BaseEntity {
    @Size(max = 90) @Pattern(regexp = "^[a-z0-9-]*$", message = "Use lowercase letters, numbers and dashes only.") public String slug;
    @NotBlank(message = "Title is required.") @Size(min = 3, max = 140) public String title;
    @NotBlank public String category;
    @NotBlank @Pattern(regexp = "draft|published") public String status = "draft";
    @NotNull(message = "Pick a date.") public LocalDate date;
    @NotBlank(message = "Start time is required.") @Pattern(regexp = TIME, message = "Use HH:mm.") public String startTime;
    @Pattern(regexp = TIME, message = "Use HH:mm.") public String endTime = "";
    @NotBlank(message = "Venue is required.") @Size(max = 140) public String venue;
    @NotBlank(message = "City is required.") @Size(max = 80) public String city;
    @Pattern(regexp = URL, message = "Enter a full URL.") public String mapUrl = "";
    @Pattern(regexp = URL, message = "Enter a full URL.") public String posterUrl = "";
    public String tone = "scene";
    @Size(max = 6000) public String description = "";
    @JdbcTypeCode(SqlTypes.JSON) public List<Map<String, Object>> agenda = new ArrayList<>();
    @Size(max = 4000) public String summary = "";
    @Min(0) public int mediaCount;

    public interface Repo extends JpaRepository<Event, String> {
      Optional<Event> findBySlug(String slug);
      List<Event> findByStatusAndDateBetweenOrderByDateAscStartTimeAsc(String status, LocalDate from, LocalDate to);
    }
  }

  @Entity
  @Table(name = "updates")
  public static class NewsUpdate extends BaseEntity {
    @Size(max = 90) @Pattern(regexp = "^[a-z0-9-]*$", message = "Use lowercase letters, numbers and dashes only.") public String slug;
    @NotBlank(message = "Title is required.") @Size(min = 5, max = 160) public String title;
    @NotBlank public String category;
    @NotBlank @Pattern(regexp = "draft|published|scheduled") public String status = "draft";
    public boolean important;
    public Instant publishAt;
    @Pattern(regexp = URL, message = "Enter a full URL.") public String imageUrl = "";
    public String tone = "scene";
    @Size(max = 400) public String summary = "";
    @Size(max = 20000) public String body = "";

    public interface Repo extends JpaRepository<NewsUpdate, String> {
      Optional<NewsUpdate> findBySlug(String slug);
    }
  }

  @Entity
  @Table(name = "journey_items")
  public static class JourneyItem extends BaseEntity {
    @Column(name = "sort_order") public int order;
    @NotBlank(message = "Year or period is required.") @Size(max = 20) public String year;
    @NotBlank public String category;
    @NotBlank(message = "Title is required.") @Size(max = 140) public String title;
    @Size(max = 2000) public String description = "";
    @Pattern(regexp = URL, message = "Enter a full URL.") public String imageUrl = "";
    public String tone = "warm scene";
    @Size(max = 80) public String relatedLabel = "";
    @Pattern(regexp = URL, message = "Enter a full URL starting with https://") public String relatedUrl = "";

    public interface Repo extends JpaRepository<JourneyItem, String> {}
  }

  @Entity
  @Table(name = "services")
  public static class ServiceItem extends BaseEntity {
    @NotBlank(message = "Title is required.") @Size(max = 140) public String title;
    @NotBlank public String category;
    @Pattern(regexp = "^$|^\\d{4}-\\d{2}-\\d{2}$") public String date = "";
    @Size(max = 2000) public String description = "";
    @Pattern(regexp = URL, message = "Enter a full URL.") public String imageUrl = "";
    public String tone = "scene";

    public interface Repo extends JpaRepository<ServiceItem, String> {}
  }

  @Entity
  @Table(name = "albums")
  public static class Album extends BaseEntity {
    @NotBlank(message = "Album name is required.") @Size(min = 2, max = 80) public String name;

    public interface Repo extends JpaRepository<Album, String> {}
  }

  @Entity
  @Table(name = "gallery_items")
  public static class GalleryItem extends BaseEntity {
    @NotBlank @Pattern(regexp = "image|video") public String type = "image";
    @NotBlank(message = "Add a title.") @Size(max = 140) public String title;
    @NotBlank public String category;
    @Pattern(regexp = "^$|^\\d{4}-\\d{2}-\\d{2}$") public String date = "";
    @Pattern(regexp = URL, message = "Enter a full URL.") public String url = "";
    public String tone = "scene";
    public boolean featured;
    public String albumId = "";
    @Size(max = 220) public String alt = "";
    @Pattern(regexp = URL, message = "Enter a full URL starting with https://") public String videoUrl = "";

    public interface Repo extends JpaRepository<GalleryItem, String> {}
  }

  /** Profile and settings are single JSON documents (flexible, nested). */
  @Entity
  @Table(name = "site_documents")
  public static class SiteDocument {
    @Id public String name;
    @JdbcTypeCode(SqlTypes.JSON) public Map<String, Object> data = new LinkedHashMap<>();
    public Instant updatedAt;

    @PrePersist @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public interface Repo extends JpaRepository<SiteDocument, String> {}
  }
}
