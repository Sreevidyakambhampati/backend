package in.ashakiran.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.ashakiran.content.Model.Album;
import in.ashakiran.content.Model.Event;
import in.ashakiran.content.Model.GalleryItem;
import in.ashakiran.content.Model.JourneyItem;
import in.ashakiran.content.Model.NewsUpdate;
import in.ashakiran.content.Model.ServiceItem;
import in.ashakiran.content.Model.SiteDocument;
import java.io.InputStream;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads the starter content (the same file the static public site ships with) into an EMPTY database.
 * All of it is placeholder or fictional sample content and must be replaced before launch. Disable with SEED_CONTENT=false.
 */
@Component
public class ContentSeeder implements ApplicationRunner {
  private static final Logger log = LoggerFactory.getLogger(ContentSeeder.class);
  private final ObjectMapper mapper;
  private final SiteDocument.Repo docs;
  private final Event.Repo events;
  private final NewsUpdate.Repo updates;
  private final JourneyItem.Repo journey;
  private final ServiceItem.Repo services;
  private final Album.Repo albums;
  private final GalleryItem.Repo gallery;
  private final boolean enabled;

  public ContentSeeder(ObjectMapper mapper, SiteDocument.Repo docs, Event.Repo events, NewsUpdate.Repo updates, JourneyItem.Repo journey,
      ServiceItem.Repo services, Album.Repo albums, GalleryItem.Repo gallery, @Value("${app.seed-content:true}") boolean enabled) {
    this.mapper = mapper;
    this.docs = docs;
    this.events = events;
    this.updates = updates;
    this.journey = journey;
    this.services = services;
    this.albums = albums;
    this.gallery = gallery;
    this.enabled = enabled;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    if (!enabled || docs.existsById("profile")) return;
    try (InputStream in = new ClassPathResource("seed/content.json").getInputStream()) {
      JsonNode root = mapper.readTree(in);
      for (String name : new String[] {"profile", "settings"}) {
        SiteDocument d = new SiteDocument();
        d.name = name;
        d.data = mapper.convertValue(root.get(name), mapper.getTypeFactory().constructMapType(Map.class, String.class, Object.class));
        docs.save(d);
      }
      load(root, "events", Event.class, events);
      load(root, "updates", NewsUpdate.class, updates);
      load(root, "journey", JourneyItem.class, journey);
      load(root, "services", ServiceItem.class, services);
      load(root, "albums", Album.class, albums);
      load(root, "gallery", GalleryItem.class, gallery);
      log.info("Seeded starter content (placeholder / fictional sample data — replace before launch).");
    }
  }

  private <T extends in.ashakiran.common.BaseEntity> void load(JsonNode root, String key, Class<T> type, JpaRepository<T, String> repo) throws Exception {
    for (JsonNode n : root.path(key)) {
      T e = mapper.treeToValue(n, type);
      e.id = n.path("id").asText();
      repo.save(e);
    }
  }
}
