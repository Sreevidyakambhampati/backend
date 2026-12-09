package in.ashakiran.content;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.ashakiran.common.CrudController;
import in.ashakiran.common.Ids;
import in.ashakiran.content.Model.Album;
import in.ashakiran.content.Model.Event;
import in.ashakiran.content.Model.GalleryItem;
import in.ashakiran.content.Model.JourneyItem;
import in.ashakiran.content.Model.NewsUpdate;
import in.ashakiran.content.Model.ServiceItem;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin CRUD endpoints for each content collection (contract: see CrudController). */
public final class ContentControllers {
  private ContentControllers() {}

  /** Makes a slug unique by appending -2, -3… when another record already uses it. */
  static String uniqueSlug(String wanted, String title, String selfId, Function<String, java.util.Optional<String>> idForSlug) {
    String base = (wanted == null || wanted.isBlank()) ? Ids.slugify(title) : wanted;
    String slug = base;
    int n = 2;
    Predicate<String> taken = (s) -> idForSlug.apply(s).filter((id) -> !id.equals(selfId)).isPresent();
    while (taken.test(slug)) slug = base + "-" + n++;
    return slug;
  }

  @RestController
  @RequestMapping("/admin/events")
  public static class Events extends CrudController<Event> {
    private final Event.Repo events;

    public Events(Event.Repo repo, ObjectMapper m, Validator v) {
      super(repo, m, v, Event.class, "e", "Event");
      this.events = repo;
    }

    @Override protected List<Event> sorted(List<Event> all) {
      return all.stream().sorted(Comparator.comparing((Event e) -> e.date, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }

    @Override protected void beforeSave(Event e, boolean isNew) {
      e.slug = uniqueSlug(e.slug, e.title, e.id, (s) -> events.findBySlug(s).map((x) -> x.id));
      if (e.endTime != null && !e.endTime.isBlank() && e.endTime.compareTo(e.startTime) <= 0) {
        throw new in.ashakiran.common.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "End time must be after the start time.",
            java.util.Map.of("endTime", "End time must be after the start time."));
      }
    }
  }

  @RestController
  @RequestMapping("/admin/updates")
  public static class Updates extends CrudController<NewsUpdate> {
    private final NewsUpdate.Repo updates;

    public Updates(NewsUpdate.Repo repo, ObjectMapper m, Validator v) {
      super(repo, m, v, NewsUpdate.class, "u", "Update");
      this.updates = repo;
    }

    @Override protected List<NewsUpdate> sorted(List<NewsUpdate> all) {
      return all.stream().sorted(Comparator.comparing((NewsUpdate u) -> u.publishAt == null ? u.updatedAt : u.publishAt, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }

    @Override protected void beforeSave(NewsUpdate u, boolean isNew) {
      u.slug = uniqueSlug(u.slug, u.title, u.id, (s) -> updates.findBySlug(s).map((x) -> x.id));
      if ("published".equals(u.status) && u.publishAt == null) u.publishAt = Instant.now();
      if ("scheduled".equals(u.status) && u.publishAt == null) {
        throw new in.ashakiran.common.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "Choose when the update should go live.");
      }
    }
  }

  @RestController
  @RequestMapping("/admin/journey")
  public static class Journey extends CrudController<JourneyItem> {
    private final JourneyItem.Repo journey;

    public Journey(JourneyItem.Repo repo, ObjectMapper m, Validator v) {
      super(repo, m, v, JourneyItem.class, "j", "Milestone");
      this.journey = repo;
    }

    @Override protected List<JourneyItem> sorted(List<JourneyItem> all) {
      return all.stream().sorted(Comparator.comparingInt((JourneyItem j) -> j.order)).toList();
    }

    @Override protected void beforeSave(JourneyItem j, boolean isNew) {
      if (isNew) j.order = journey.findAll().stream().mapToInt((x) -> x.order).max().orElse(0) + 1;
    }

    @Override protected void applyOrder(JourneyItem j, int position) { j.order = position; }
  }

  @RestController
  @RequestMapping("/admin/services")
  public static class Services extends CrudController<ServiceItem> {
    public Services(ServiceItem.Repo repo, ObjectMapper m, Validator v) { super(repo, m, v, ServiceItem.class, "s", "Initiative"); }

    @Override protected List<ServiceItem> sorted(List<ServiceItem> all) {
      return all.stream().sorted(Comparator.comparing((ServiceItem s) -> s.createdAt, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }
  }

  @RestController
  @RequestMapping("/admin/albums")
  public static class Albums extends CrudController<Album> {
    public Albums(Album.Repo repo, ObjectMapper m, Validator v) { super(repo, m, v, Album.class, "a", "Album"); }

    @Override protected List<Album> sorted(List<Album> all) {
      return all.stream().sorted(Comparator.comparing((Album a) -> a.createdAt, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }
  }

  @RestController
  @RequestMapping("/admin/gallery")
  public static class Gallery extends CrudController<GalleryItem> {
    public Gallery(GalleryItem.Repo repo, ObjectMapper m, Validator v) { super(repo, m, v, GalleryItem.class, "g", "Media item"); }

    @Override protected List<GalleryItem> sorted(List<GalleryItem> all) {
      return all.stream().sorted(Comparator.comparing((GalleryItem g) -> g.date == null ? "" : g.date).reversed()).toList();
    }
  }
}
