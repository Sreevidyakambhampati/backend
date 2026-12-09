package in.ashakiran.content;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Safe clean-up of replaced or removed images. Nothing is deleted at the moment an image is replaced:
 * 1. Once a day, an active image older than the grace period (default 7 days) that no record references any more
 *    (searched in every text/JSON column of the configured schemas, e.g. content + social posts) is MOVED to uploads/trash.
 * 2. Trashed images that are referenced again are restored; trashed images older than the purge period (default 30 days) are deleted.
 * If any reference query fails, the run stops without touching files.
 */
@Component
public class MediaSweeper {
  private static final Logger log = LoggerFactory.getLogger(MediaSweeper.class);
  private final MediaFile.Repo media;
  private final JdbcTemplate jdbc;
  private final Path dir;
  private final Path trash;
  private final boolean enabled;
  private final Duration grace;
  private final Duration purge;
  private final List<String> schemas;

  public MediaSweeper(MediaFile.Repo media, JdbcTemplate jdbc, @Value("${app.upload-dir}") String dir,
      @Value("${app.media.sweep-enabled:true}") boolean enabled, @Value("${app.media.grace-days:7}") long graceDays,
      @Value("${app.media.purge-days:30}") long purgeDays, @Value("${app.media.reference-schemas:ak_content,ak_social}") List<String> schemas) {
    this.media = media;
    this.jdbc = jdbc;
    this.dir = Path.of(dir).toAbsolutePath().normalize();
    this.trash = this.dir.resolve("trash");
    this.enabled = enabled;
    this.grace = Duration.ofDays(graceDays);
    this.purge = Duration.ofDays(purgeDays);
    this.schemas = schemas.stream().map(String::trim).filter((s) -> s.matches("[A-Za-z0-9_]+")).toList();
  }

  @Scheduled(cron = "${app.media.sweep-cron:0 30 3 * * *}", zone = "${app.time-zone:Asia/Kolkata}")
  public void sweep() {
    if (!enabled) return;
    try {
      List<String[]> columns = textColumns();
      Instant now = Instant.now();
      int trashed = 0, restored = 0, purged = 0;
      for (MediaFile m : media.findByStatusAndCreatedAtBefore("active", now.minus(grace))) {
        if (referenced(columns, m.fileName)) continue;
        Files.createDirectories(trash);
        Path src = dir.resolve(m.path).normalize();
        if (src.startsWith(dir) && Files.exists(src)) Files.move(src, trash.resolve(m.fileName), StandardCopyOption.REPLACE_EXISTING);
        m.status = "trashed";
        m.trashedAt = now;
        media.save(m);
        trashed++;
      }
      for (MediaFile m : media.findByStatusAndTrashedAtBefore("trashed", now)) {
        Path inTrash = trash.resolve(m.fileName).normalize();
        if (referenced(columns, m.fileName)) {
          if (Files.exists(inTrash)) Files.move(inTrash, dir.resolve(m.path).normalize(), StandardCopyOption.REPLACE_EXISTING);
          m.status = "active";
          m.trashedAt = null;
          media.save(m);
          restored++;
        } else if (m.trashedAt.isBefore(now.minus(purge))) {
          if (inTrash.startsWith(trash)) Files.deleteIfExists(inTrash);
          m.status = "purged";
          media.save(m);
          purged++;
        }
      }
      if (trashed + restored + purged > 0) log.info("Media sweep: {} moved to trash, {} restored, {} purged", trashed, restored, purged);
    } catch (Exception e) {
      log.warn("Media sweep skipped: {}", e.getMessage());
    }
  }

  private List<String[]> textColumns() {
    List<String[]> out = new ArrayList<>();
    for (String schema : schemas) {
      jdbc.query("SELECT table_name, column_name FROM information_schema.columns WHERE table_schema = ? AND table_name <> 'media'"
          + " AND table_name NOT LIKE 'flyway%' AND data_type IN ('varchar','text','mediumtext','longtext','json')",
          (rs) -> { out.add(new String[] {schema, rs.getString(1), rs.getString(2)}); }, schema);
    }
    if (out.isEmpty()) throw new IllegalStateException("no reference columns found");
    return out;
  }

  /** File names are random [a-z0-9]{12}.ext, so a plain substring search has no realistic false matches. */
  private boolean referenced(List<String[]> columns, String fileName) {
    String like = "%" + fileName + "%";
    for (String[] c : columns) {
      String sql = "SELECT 1 FROM `" + c[0] + "`.`" + c[1] + "` WHERE CAST(`" + c[2] + "` AS CHAR) LIKE ? LIMIT 1";
      if (!jdbc.queryForList(sql, like).isEmpty()) return true;
    }
    return false;
  }
}
