package in.ashakiran.content;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.content.Model.Album;
import in.ashakiran.content.Model.Event;
import in.ashakiran.content.Model.GalleryItem;
import in.ashakiran.content.Model.JourneyItem;
import in.ashakiran.content.Model.NewsUpdate;
import in.ashakiran.content.Model.ServiceItem;
import in.ashakiran.content.Model.SiteDocument;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Profile & settings documents, and the public read model the website renders. */
@RestController
public class SiteController {
  private final SiteDocument.Repo docs;
  private final Event.Repo events;
  private final NewsUpdate.Repo updates;
  private final JourneyItem.Repo journey;
  private final ServiceItem.Repo services;
  private final Album.Repo albums;
  private final GalleryItem.Repo gallery;

  public SiteController(SiteDocument.Repo docs, Event.Repo events, NewsUpdate.Repo updates, JourneyItem.Repo journey,
      ServiceItem.Repo services, Album.Repo albums, GalleryItem.Repo gallery) {
    this.docs = docs;
    this.events = events;
    this.updates = updates;
    this.journey = journey;
    this.services = services;
    this.albums = albums;
    this.gallery = gallery;
  }

  Map<String, Object> doc(String name) {
    return docs.findById(name).map((d) -> d.data).orElseGet(LinkedHashMap::new);
  }

  @Transactional
  Map<String, Object> merge(String name, Map<String, Object> patch) {
    SiteDocument d = docs.findById(name).orElseGet(() -> {
      SiteDocument n = new SiteDocument();
      n.name = name;
      return n;
    });
    Map<String, Object> next = new LinkedHashMap<>(d.data);
    patch.forEach(next::put); // shallow merge, same as the admin's local mode
    d.data = next;
    return docs.save(d).data;
  }

  @GetMapping("/admin/profile")
  public Map<String, Object> profile() { return doc("profile"); }

  @PutMapping("/admin/profile")
  public Map<String, Object> saveProfile(@RequestBody Map<String, Object> patch) {
    CurrentUser.require("editContent", "manageSettings");
    // Official social links are a settings-level change (Super Admin).
    if (patch.containsKey("social") || patch.containsKey("socialHandles")) CurrentUser.require("manageSettings");
    Object name = patch.get("nameEn");
    if (name != null && name.toString().trim().length() < 2) throw ApiException.badRequest("Name is required.");
    return merge("profile", patch);
  }

  @GetMapping("/admin/settings")
  public Map<String, Object> settings() { return doc("settings"); }

  @PutMapping("/admin/settings")
  public Map<String, Object> saveSettings(@RequestBody Map<String, Object> patch) {
    CurrentUser.require("manageSettings");
    Object title = patch.get("metaTitle");
    if (title != null && (title.toString().isBlank() || title.toString().length() > 70)) throw ApiException.badRequest("Site title must be 1–70 characters.");
    return merge("settings", patch);
  }

  /** Everything the public website needs, in the same shape as user/public/data/content.json. */
  @GetMapping("/public/site")
  public ResponseEntity<Map<String, Object>> site() {
    Instant now = Instant.now();
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("version", 1);
    out.put("generatedAt", now);
    out.put("profile", doc("profile"));
    out.put("settings", doc("settings"));
    out.put("journey", journey.findAll().stream().sorted(Comparator.comparingInt((JourneyItem j) -> j.order)).toList());
    out.put("services", services.findAll());
    out.put("events", events.findAll().stream().filter((e) -> "published".equals(e.status)).sorted(Comparator.comparing((Event e) -> e.date)).toList());
    out.put("updates", updates.findAll().stream()
        .filter((u) -> "published".equals(u.status) || ("scheduled".equals(u.status) && u.publishAt != null && !u.publishAt.isAfter(now)))
        .map((u) -> { if ("scheduled".equals(u.status)) u.status = "published"; return u; })
        .sorted(Comparator.comparing((NewsUpdate u) -> u.publishAt, Comparator.nullsLast(Comparator.reverseOrder()))).toList());
    out.put("albums", albums.findAll());
    out.put("gallery", gallery.findAll());
    return ResponseEntity.ok().cacheControl(CacheControl.maxAge(60, TimeUnit.SECONDS).cachePublic()).body(out);
  }

  List<Event> publishedBetween(java.time.LocalDate from, java.time.LocalDate to) {
    return events.findByStatusAndDateBetweenOrderByDateAscStartTimeAsc("published", from, to);
  }
}
