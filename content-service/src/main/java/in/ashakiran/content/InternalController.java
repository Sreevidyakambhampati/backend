package in.ashakiran.content;

import in.ashakiran.common.Ids;
import in.ashakiran.content.Model.Event;
import in.ashakiran.content.Model.NewsUpdate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service API (X-Internal-Token). Not routed by the gateway. */
@RestController
@RequestMapping("/internal")
public class InternalController {
  private final Event.Repo events;
  private final NewsUpdate.Repo updates;

  public InternalController(Event.Repo events, NewsUpdate.Repo updates) {
    this.events = events;
    this.updates = updates;
  }

  public record EventDay(LocalDate date, String id, String title, String startTime, String endTime, String venue, String city) {}

  /** Published programmes in a date range. engagement-service uses this to block appointment days. */
  @GetMapping("/events/days")
  public List<EventDay> eventDays(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    if (to.isBefore(from) || from.plusDays(400).isBefore(to)) throw in.ashakiran.common.ApiException.badRequest("Invalid range.");
    return events.findByStatusAndDateBetweenOrderByDateAscStartTimeAsc("published", from, to).stream()
        .map((e) -> new EventDay(e.date, e.id, e.title, e.startTime, e.endTime, e.venue, e.city)).toList();
  }

  /** Creates a published website update (social-service's "Website Updates" destination). */
  @PostMapping("/updates")
  @Transactional
  public NewsUpdate createUpdate(@RequestBody Map<String, String> b) {
    NewsUpdate u = new NewsUpdate();
    u.id = Ids.newId("u");
    String title = b.getOrDefault("title", "Update");
    u.title = title.length() < 5 ? title + " — update" : (title.length() > 160 ? title.substring(0, 160) : title);
    String base = Ids.slugify(u.title);
    String slug = base;
    int n = 2;
    while (updates.findBySlug(slug).isPresent()) slug = base + "-" + n++;
    u.slug = slug;
    u.category = b.getOrDefault("category", "Announcement");
    u.status = "published";
    u.publishAt = Instant.now();
    u.imageUrl = b.getOrDefault("imageUrl", "");
    u.tone = b.getOrDefault("tone", "scene");
    String body = b.getOrDefault("body", "");
    u.summary = b.getOrDefault("summary", body.length() > 180 ? body.substring(0, 180) : body);
    u.body = body;
    return updates.save(u);
  }
}
