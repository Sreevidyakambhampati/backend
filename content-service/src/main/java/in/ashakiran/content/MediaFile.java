package in.ashakiran.content;

import in.ashakiran.common.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** One uploaded image. `path` is relative to the upload directory; the file is on disk, never in the database. */
@Entity
@Table(name = "media")
public class MediaFile extends BaseEntity {
  public String fileName;
  public String path;
  public String originalName;
  public String contentType;
  public long sizeBytes;
  public Integer width;
  public Integer height;
  public String uploadedBy;
  /** active | trashed | purged */
  public String status = "active";
  public Instant trashedAt;

  public interface Repo extends JpaRepository<MediaFile, String> {
    Optional<MediaFile> findByFileName(String fileName);
    List<MediaFile> findByStatusAndCreatedAtBefore(String status, Instant before);
    List<MediaFile> findByStatusAndTrashedAtBefore(String status, Instant before);
  }
}
