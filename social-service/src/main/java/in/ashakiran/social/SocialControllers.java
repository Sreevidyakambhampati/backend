package in.ashakiran.social;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.common.Ids;
import in.ashakiran.social.Model.SocialAccount;
import in.ashakiran.social.Model.SocialPost;
import java.io.IOException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

public final class SocialControllers {
  private SocialControllers() {}

  @RestController
  @RequestMapping("/admin/social/accounts")
  public static class Accounts {
    private final SocialAccount.Repo repo;
    private final PublishingService publishing;

    public Accounts(SocialAccount.Repo repo, PublishingService publishing) {
      this.repo = repo;
      this.publishing = publishing;
    }

    @GetMapping
    public List<SocialAccount> list() { return repo.findAll(); }

    /** Lets the dashboard say honestly whether posts really go out. */
    @GetMapping("/mode")
    public Map<String, String> mode() { return Map.of("publishMode", publishing.simulated() ? "simulate" : "live"); }

    private SocialAccount find(String id) { return repo.findById(id).orElseThrow(() -> ApiException.notFound("Account")); }

    /**
     * Starts a connection. With real credentials this returns the platform's OAuth authorisation URL;
     * in simulate mode it marks the account connected so the workflow can be tested.
     */
    @PostMapping("/{id}/connect")
    @Transactional
    public Map<String, Object> connect(@PathVariable String id) {
      CurrentUser.require("manageSettings");
      SocialAccount a = find(id);
      if (!publishing.simulated()) {
        throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "Connecting " + id + " needs the platform's developer app (client ID/secret and an approved review) configured on the server.");
      }
      a.status = "connected";
      a.connectedAt = Instant.now();
      a.accountName = "Simulated connection";
      return Map.of("account", repo.save(a), "simulated", true);
    }

    @PostMapping("/{id}/disconnect")
    @Transactional
    public SocialAccount disconnect(@PathVariable String id) {
      CurrentUser.require("manageSettings");
      SocialAccount a = find(id);
      a.status = "not_connected";
      a.connectedAt = null;
      a.accountName = "";
      return repo.save(a);
    }

    @PutMapping("/{id}")
    @Transactional
    public SocialAccount update(@PathVariable String id, @RequestBody Map<String, String> b) {
      CurrentUser.require("manageSettings");
      SocialAccount a = find(id);
      if (b.containsKey("status")) {
        String s = b.get("status");
        if (!Set.of("connected", "not_connected", "expired").contains(s)) throw ApiException.badRequest("Unknown status.");
        if ("connected".equals(s)) return (SocialAccount) connect(id).get("account");
        a.status = s;
      }
      return repo.save(a);
    }
  }

  @RestController
  @RequestMapping("/admin/social/posts")
  public static class Posts {
    private final SocialPost.Repo repo;
    private final PublishingService publishing;
    private final ObjectMapper mapper;

    public Posts(SocialPost.Repo repo, PublishingService publishing, ObjectMapper mapper) {
      this.repo = repo;
      this.publishing = publishing;
      this.mapper = mapper;
    }

    private SocialPost find(String id) { return repo.findById(id).orElseThrow(() -> ApiException.notFound("Post")); }

    /** Reads the composer body onto a new or existing post (ignores client-sent status/results). */
    private SocialPost fromBody(JsonNode body) {
      String id = body.path("id").asText("");
      SocialPost p = id.isBlank() ? new SocialPost() : repo.findById(id).orElseGet(SocialPost::new);
      if (p.id != null && !Set.of("draft", "scheduled", "changes_requested").contains(p.status) && !p.status.equals("failed")) {
        throw ApiException.conflict("This post was already sent. Duplicate it to make changes.");
      }
      try {
        mapper.readerForUpdating(p).readValue(body);
      } catch (IOException e) {
        throw ApiException.badRequest("The post could not be read.");
      }
      if (p.id == null) {
        p.id = Ids.newId("p");
        p.createdBy = CurrentUser.name();
      }
      return p;
    }

    @GetMapping
    public List<SocialPost> list() {
      return repo.findAll().stream().sorted(Comparator.comparing((SocialPost p) -> p.createdAt).reversed()).toList();
    }

    @GetMapping("/{id}")
    public SocialPost get(@PathVariable String id) { return find(id); }

    /** Save draft (new). */
    @PostMapping
    @Transactional
    public ResponseEntity<SocialPost> create(@RequestBody JsonNode body) {
      CurrentUser.require("editContent", "publishSocial");
      SocialPost p = fromBody(body);
      p.status = "draft";
      p.results = new java.util.LinkedHashMap<>();
      return ResponseEntity.status(HttpStatus.CREATED).body(repo.save(p));
    }

    /** Save draft (existing). */
    @PutMapping("/{id}")
    @Transactional
    public SocialPost update(@PathVariable String id, @RequestBody JsonNode body) {
      CurrentUser.require("editContent", "publishSocial");
      ((com.fasterxml.jackson.databind.node.ObjectNode) body).put("id", id);
      SocialPost p = fromBody(body);
      p.status = "draft";
      p.scheduledAt = null;
      return repo.save(p);
    }

    @PostMapping("/schedule")
    @Transactional
    public SocialPost schedule(@RequestBody JsonNode body) {
      CurrentUser.require("publishSocial");
      SocialPost p = fromBody(body);
      Instant at;
      try { at = Instant.parse(body.path("scheduledAt").asText()); } catch (Exception e) { throw ApiException.badRequest("Choose when to publish."); }
      if (at.isBefore(Instant.now().plusSeconds(240))) throw ApiException.badRequest("Pick a time at least 5 minutes from now.");
      PublishingService.validate(p);
      p.scheduledAt = at;
      p.status = "scheduled";
      p.results = new java.util.LinkedHashMap<>();
      return repo.save(p);
    }

    @PostMapping("/publish")
    @Transactional
    public SocialPost publish(@RequestBody JsonNode body) {
      CurrentUser.require("publishSocial");
      SocialPost p = fromBody(body);
      PublishingService.validate(p);
      publishing.sendAll(p);
      return repo.save(p);
    }

    @PostMapping("/{id}/retry")
    @Transactional
    public SocialPost retry(@PathVariable String id, @RequestBody Map<String, String> b) {
      CurrentUser.require("publishSocial");
      SocialPost p = find(id);
      String platform = b.get("platform");
      if (platform == null || !p.platforms.contains(platform)) throw ApiException.badRequest("Unknown destination.");
      Map<String, Object> current = p.results.get(platform);
      if (current == null || !"failed".equals(current.get("status"))) throw ApiException.badRequest("Only failed destinations can be retried.");
      p.results.put(platform, publishing.send(p, platform));
      p.status = PublishingService.overallStatus(p);
      return repo.save(p);
    }

    @PostMapping("/{id}/whatsapp/approve")
    @Transactional
    public SocialPost approve(@PathVariable String id) {
      CurrentUser.require("approveWhatsapp");
      SocialPost p = whatsapp(id, "awaiting_approval");
      p.results.put("whatsappChannel", PublishingService.result("approved", "Approved by " + CurrentUser.name() + ". Copy the post and publish it in the official channel."));
      p.status = PublishingService.overallStatus(p);
      return repo.save(p);
    }

    @PostMapping("/{id}/whatsapp/reject")
    @Transactional
    public SocialPost reject(@PathVariable String id, @RequestBody(required = false) Map<String, String> b) {
      CurrentUser.require("approveWhatsapp");
      SocialPost p = whatsapp(id, "awaiting_approval");
      String reason = b == null ? "" : b.getOrDefault("reason", "");
      p.results.put("whatsappChannel", PublishingService.result("changes_requested", reason.isBlank() ? "Changes requested." : reason.trim()));
      p.status = PublishingService.overallStatus(p);
      return repo.save(p);
    }

    @PostMapping("/{id}/whatsapp/posted")
    @Transactional
    public SocialPost posted(@PathVariable String id) {
      CurrentUser.require("publishSocial", "approveWhatsapp");
      SocialPost p = whatsapp(id, "approved");
      p.results.put("whatsappChannel", PublishingService.result("published", "Posted to the official WhatsApp Channel by " + CurrentUser.name() + "."));
      p.status = PublishingService.overallStatus(p);
      return repo.save(p);
    }

    private SocialPost whatsapp(String id, String expected) {
      SocialPost p = find(id);
      Map<String, Object> r = p.results == null ? null : p.results.get("whatsappChannel");
      if (r == null || !expected.equals(r.get("status"))) throw ApiException.conflict("The WhatsApp step is not at that stage any more. Refresh the page.");
      return p;
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable String id) {
      CurrentUser.require("deleteContent");
      repo.delete(find(id));
      return ResponseEntity.noContent().build();
    }
  }

  /** Sends scheduled posts when their time arrives (checked every 30 seconds). */
  @Component
  public static class Scheduler {
    private static final Logger log = LoggerFactory.getLogger(Scheduler.class);
    private final SocialPost.Repo repo;
    private final PublishingService publishing;

    public Scheduler(SocialPost.Repo repo, PublishingService publishing) {
      this.repo = repo;
      this.publishing = publishing;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 15_000)
    @Transactional
    public void run() {
      for (SocialPost p : repo.findByStatusAndScheduledAtBefore("scheduled", Instant.now())) {
        try {
          publishing.sendAll(p);
          repo.save(p);
          log.info("Sent scheduled post {} -> {}", p.id, p.status);
        } catch (Exception e) {
          log.error("Scheduled post {} failed: {}", p.id, e.getMessage());
        }
      }
    }
  }
}
