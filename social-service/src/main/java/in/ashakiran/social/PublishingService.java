package in.ashakiran.social;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.InternalClient;
import in.ashakiran.social.Model.SocialAccount;
import in.ashakiran.social.Model.SocialPost;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Sends a post to each destination and records a result per platform.
 *
 * SOCIAL_PUBLISH_MODE=simulate (default): no request is made to any social network; connected accounts
 *   return a "Simulated" success so the workflow can be exercised end to end.
 * Real platform publishing needs each platform's approved developer app and OAuth tokens stored server-side;
 *   implement {@link #sendToPlatform} per platform (Graph API, X API, LinkedIn API) when credentials exist.
 * Website Updates always works: it creates a published update in content-service.
 * WhatsApp Channel is never automated: it waits for Super Admin approval, then the team posts it manually.
 */
@Service
public class PublishingService {
  private static final Logger log = LoggerFactory.getLogger(PublishingService.class);
  public static final Set<String> TARGETS = Set.of("instagram", "facebook", "x", "linkedin", "website", "whatsappChannel");
  static final Map<String, Integer> LIMITS = Map.of("instagram", 2200, "facebook", 63206, "x", 280, "linkedin", 3000, "website", 5000, "whatsappChannel", 1024);

  private final SocialAccount.Repo accounts;
  private final RestClient content;
  private final String mode;

  public PublishingService(SocialAccount.Repo accounts, @Value("${app.content-service-url}") String contentUrl,
      @Value("${app.internal-token}") String token, @Value("${app.publish-mode:simulate}") String mode) {
    this.accounts = accounts;
    this.content = InternalClient.create(contentUrl, token);
    this.mode = mode;
  }

  public boolean simulated() { return "simulate".equals(mode); }

  static Map<String, Object> result(String status, String message) {
    Map<String, Object> r = new LinkedHashMap<>();
    r.put("status", status);
    r.put("at", Instant.now().toString());
    r.put("message", message);
    return r;
  }

  public static String composeText(SocialPost p, String platform) {
    Map<String, Object> c = p.custom == null ? null : p.custom.get(platform);
    String base = c != null && c.get("caption") instanceof String s && !s.isBlank() ? s : p.caption;
    StringBuilder sb = new StringBuilder(base == null ? "" : base.trim());
    if (p.hashtags != null && !p.hashtags.isBlank()) sb.append("\n\n").append(p.hashtags.trim());
    if (!platform.equals("instagram") && p.link != null && !p.link.isBlank()) sb.append("\n\n").append(p.link.trim());
    return sb.toString();
  }

  /** Server-side checks mirroring the composer (never trust the browser). */
  public static void validate(SocialPost p) {
    if (p.platforms == null || p.platforms.isEmpty()) throw ApiException.badRequest("Choose at least one destination.");
    if (!TARGETS.containsAll(p.platforms)) throw ApiException.badRequest("Unknown destination.");
    if (p.caption == null || p.caption.isBlank()) throw ApiException.badRequest("Write a caption.");
    if (p.link != null && !p.link.isBlank() && !p.link.matches("^https?://\\S+$")) throw ApiException.badRequest("The link must be a full URL starting with https://");
    for (String pl : p.platforms) {
      String text = composeText(p, pl);
      int len = pl.equals("x") ? text.replaceAll("https?://\\S+", "x".repeat(23)).length() : text.length();
      if (len > LIMITS.get(pl)) throw ApiException.badRequest(pl + ": " + len + "/" + LIMITS.get(pl) + " characters. Shorten it or add a custom caption.");
      if (pl.equals("instagram") && (p.mediaUrl == null || p.mediaUrl.isBlank())) throw ApiException.badRequest("Instagram needs an image.");
    }
  }

  public void sendAll(SocialPost p) {
    p.results = new LinkedHashMap<>();
    for (String pl : p.platforms) p.results.put(pl, send(p, pl));
    p.status = overallStatus(p);
    p.sentAt = Instant.now();
  }

  public Map<String, Object> send(SocialPost p, String platform) {
    if (platform.equals("whatsappChannel")) return result("awaiting_approval", "Waiting for a Super Admin to approve.");
    if (platform.equals("website")) return publishWebsite(p);
    SocialAccount acc = accounts.findById(platform).orElse(null);
    if (acc == null || !"connected".equals(acc.status)) {
      return result("failed", "Account is not connected. Reconnect it in Social Accounts, then retry. Nothing was posted.");
    }
    return sendToPlatform(p, platform);
  }

  /** Extension point for real platform APIs. */
  protected Map<String, Object> sendToPlatform(SocialPost p, String platform) {
    if (simulated()) return result("published", "Simulated (SOCIAL_PUBLISH_MODE=simulate) — nothing was posted to " + platform + ".");
    return result("failed", "Publishing to " + platform + " is not configured on the server yet. Nothing was posted.");
  }

  private Map<String, Object> publishWebsite(SocialPost p) {
    Map<String, Object> custom = p.custom == null ? Map.of() : p.custom.getOrDefault("website", Map.of());
    String body = custom.get("caption") instanceof String s && !s.isBlank() ? s : p.caption;
    String title = custom.get("title") instanceof String t && !t.isBlank() ? t : firstSentence(p.caption);
    Map<String, String> req = new LinkedHashMap<>();
    req.put("title", title);
    req.put("category", custom.get("category") instanceof String c && !c.isBlank() ? c : "Announcement");
    req.put("body", body);
    req.put("summary", body.length() > 180 ? body.substring(0, 180) : body);
    req.put("imageUrl", p.mediaUrl == null ? "" : p.mediaUrl);
    req.put("tone", p.mediaTone == null ? "scene" : p.mediaTone);
    try {
      content.post().uri("/internal/updates").body(req).retrieve().toBodilessEntity();
      return result("published", "Published to Website Updates.");
    } catch (Exception e) {
      log.error("Website update failed: {}", e.getMessage());
      return result("failed", "The website could not be updated. Retry in a moment.");
    }
  }

  static String firstSentence(String s) {
    String first = s == null ? "" : s.split("[.!?\\n]")[0].trim();
    if (first.isEmpty()) first = "Update";
    return first.length() > 90 ? first.substring(0, 90) : first;
  }

  public static String overallStatus(SocialPost p) {
    List<String> s = p.platforms.stream().map((pl) -> p.results.get(pl) == null ? "" : String.valueOf(p.results.get(pl).get("status"))).toList();
    if (s.contains("awaiting_approval")) return "awaiting_approval";
    if (s.contains("approved")) return "approved";
    if (s.contains("changes_requested")) return "changes_requested";
    if (s.stream().allMatch("published"::equals)) return "published";
    if (s.contains("published")) return "partial";
    return "failed";
  }
}
