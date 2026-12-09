package in.ashakiran.engagement;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.common.Ids;
import in.ashakiran.common.RateLimiter;
import in.ashakiran.engagement.Model.Enquiry;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

public final class EnquiryControllers {
  private EnquiryControllers() {}

  static final Set<String> STATUSES = Set.of("new", "pending", "in_progress", "resolved", "archived");
  static final Map<String, String> LABELS = Map.of("new", "New", "pending", "Pending", "in_progress", "In Progress", "resolved", "Resolved", "archived", "Archived");

  static Map<String, String> validate(Map<String, String> v) {
    Map<String, String> f = new LinkedHashMap<>();
    String name = v.getOrDefault("name", "");
    if (name.trim().length() < 2 || name.length() > 80) f.put("fullName", "Enter your full name.");
    if (AppointmentService.normaliseMobile(v.get("mobile")).length() != 10) f.put("mobile", "Enter a valid 10-digit mobile number.");
    String email = v.getOrDefault("email", "");
    if (!email.isBlank() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) f.put("email", "Enter a valid email or leave it empty.");
    if (v.getOrDefault("purpose", "").isBlank()) f.put("purpose", "Choose a purpose.");
    String subject = v.getOrDefault("subject", "");
    if (subject.trim().length() < 4 || subject.length() > 160) f.put("subject", "Add a subject (4–160 characters).");
    String message = v.getOrDefault("message", "");
    if (message.trim().length() < 10 || message.length() > 4000) f.put("message", "Describe your request (10–4000 characters).");
    return f;
  }

  /** Public Connect form (multipart, optional attachment). */
  @RestController
  @RequestMapping("/public/enquiries")
  public static class Public {
    private static final long MAX = 10L * 1024 * 1024;
    private final Enquiry.Repo repo;
    private final Path dir;
    private final RateLimiter limiter = new RateLimiter(5, Duration.ofMinutes(30));

    public Public(Enquiry.Repo repo, @Value("${app.attachment-dir}") String dir) throws IOException {
      this.repo = repo;
      this.dir = Path.of(dir).toAbsolutePath().normalize();
      Files.createDirectories(this.dir);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ResponseEntity<Map<String, Object>> submit(@RequestParam Map<String, String> params,
        @RequestPart(name = "attachment", required = false) MultipartFile attachment, HttpServletRequest req) throws IOException {
      // Honeypot: bots fill hidden fields. Pretend success, store nothing.
      if (!params.getOrDefault("bot-field", "").isBlank()) return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("reference", Ids.reference("VAK")));
      limiter.check("enq:" + RateLimiter.clientIp(req), "Too many messages from this connection. Please try again later.");

      Map<String, String> v = new LinkedHashMap<>(params);
      v.put("name", params.getOrDefault("fullName", params.getOrDefault("name", "")));
      Map<String, String> errors = validate(v);
      String ext = null;
      if (attachment != null && !attachment.isEmpty()) {
        if (attachment.getSize() > MAX) errors.put("attachment", "The file is larger than 10 MB.");
        ext = sniff(attachment.getBytes());
        if (ext == null) errors.put("attachment", "Attach a JPG, PNG or PDF file.");
      }
      if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", errors);

      Enquiry e = new Enquiry();
      e.id = Ids.newId("q");
      do { e.ref = Ids.reference("VAK"); } while (repo.existsByRef(e.ref));
      e.name = v.get("name").trim();
      e.mobile = AppointmentService.normaliseMobile(v.get("mobile"));
      e.email = v.getOrDefault("email", "").trim();
      e.district = v.getOrDefault("district", "").trim();
      e.purpose = v.get("purpose").trim();
      e.subject = v.get("subject").trim();
      e.message = v.get("message").trim();
      e.activity.add(Model.entry("Received via website"));
      if (ext != null) {
        String stored = e.id + "." + ext;
        Files.write(dir.resolve(stored), attachment.getBytes());
        e.attachmentPath = stored;
        String original = attachment.getOriginalFilename() == null ? stored : attachment.getOriginalFilename();
        e.attachmentName = original.replaceAll("[\\r\\n\"\\\\/]", "_");
        if (e.attachmentName.length() > 200) e.attachmentName = e.attachmentName.substring(0, 200);
      }
      repo.save(e);
      return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("reference", e.ref));
    }

    static String sniff(byte[] b) {
      if (b.length < 8) return null;
      if ((b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8) return "jpg";
      if ((b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
      if (b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return "pdf";
      return null;
    }
  }

  /** Enquiries CRM for staff. */
  @RestController
  @RequestMapping("/admin/enquiries")
  public static class Admin {
    private final Enquiry.Repo repo;
    private final Path dir;

    public Admin(Enquiry.Repo repo, @Value("${app.attachment-dir}") String dir) {
      this.repo = repo;
      this.dir = Path.of(dir).toAbsolutePath().normalize();
    }

    private Enquiry find(String id) {
      return repo.findById(id).orElseThrow(() -> ApiException.notFound("This enquiry"));
    }

    @GetMapping
    public List<Enquiry> list() {
      CurrentUser.require("handleEnquiries");
      return repo.findAll().stream().sorted(Comparator.comparing((Enquiry e) -> e.createdAt).reversed()).toList();
    }

    @GetMapping("/{id}")
    public Enquiry get(@PathVariable String id) {
      CurrentUser.require("handleEnquiries");
      return find(id);
    }

    /** Logged by staff (phone call, letter, walk-in). */
    @PostMapping
    @Transactional
    public ResponseEntity<Enquiry> create(@RequestBody Map<String, String> b) {
      CurrentUser.require("handleEnquiries");
      Map<String, String> errors = validate(b);
      if (!errors.isEmpty()) {
        if (errors.containsKey("fullName")) errors.put("name", errors.remove("fullName"));
        throw new ApiException(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", errors);
      }
      Enquiry e = new Enquiry();
      e.id = Ids.newId("q");
      do { e.ref = Ids.reference("VAK"); } while (repo.existsByRef(e.ref));
      e.name = b.get("name").trim();
      e.mobile = AppointmentService.normaliseMobile(b.get("mobile"));
      e.email = b.getOrDefault("email", "").trim();
      e.district = b.getOrDefault("district", "");
      e.purpose = b.get("purpose");
      e.subject = b.get("subject").trim();
      e.message = b.get("message").trim();
      e.priority = "high".equals(b.get("priority")) ? "high" : "normal";
      e.source = "staff";
      e.activity.add(Model.entry("Logged manually by " + CurrentUser.name()));
      return ResponseEntity.status(HttpStatus.CREATED).body(repo.save(e));
    }

    /** Status / assignee / priority, with an automatic activity entry. */
    @PatchMapping("/{id}")
    @Transactional
    public Enquiry change(@PathVariable String id, @RequestBody Map<String, String> patch) {
      CurrentUser.require("handleEnquiries");
      Enquiry e = find(id);
      String by = CurrentUser.name();
      if (patch.containsKey("status") && !patch.get("status").equals(e.status)) {
        String s = patch.get("status");
        if (!STATUSES.contains(s)) throw ApiException.badRequest("Unknown status.");
        e.activity.add(Model.entry(("pending".equals(s) && "new".equals(e.status) ? "Opened" : "Status changed to " + LABELS.get(s)) + " by " + by));
        e.status = s;
      }
      if (patch.containsKey("assignedTo") && !patch.get("assignedTo").equals(e.assignedTo)) {
        e.assignedTo = patch.get("assignedTo") == null ? "" : patch.get("assignedTo");
        e.activity.add(Model.entry((e.assignedTo.isBlank() ? "Unassigned" : "Assigned") + " by " + by));
      }
      if (patch.containsKey("priority") && !patch.get("priority").equals(e.priority)) {
        e.priority = "high".equals(patch.get("priority")) ? "high" : "normal";
        e.activity.add(Model.entry("Priority set to " + e.priority + " by " + by));
      }
      return repo.save(e);
    }

    @PutMapping("/{id}")
    @Transactional
    public Enquiry put(@PathVariable String id, @RequestBody Map<String, String> patch) {
      return change(id, patch);
    }

    @PostMapping("/{id}/notes")
    @Transactional
    public Enquiry note(@PathVariable String id, @RequestBody Map<String, String> b) {
      CurrentUser.require("handleEnquiries");
      String text = b.getOrDefault("text", "").trim();
      if (text.isEmpty() || text.length() > 2000) throw ApiException.badRequest("Write a note (max 2000 characters).");
      Enquiry e = find(id);
      Map<String, Object> n = new LinkedHashMap<>();
      n.put("id", Ids.newId("n"));
      n.put("author", CurrentUser.name());
      n.put("text", text);
      n.put("at", Instant.now().toString());
      e.notes.add(n);
      return repo.save(e);
    }

    /** Authenticated download of the visitor's attachment. */
    @GetMapping("/{id}/attachment")
    public ResponseEntity<Resource> attachment(@PathVariable String id) {
      CurrentUser.require("handleEnquiries");
      Enquiry e = find(id);
      if (e.attachmentPath == null) throw ApiException.notFound("Attachment");
      Path p = dir.resolve(e.attachmentPath).normalize();
      if (!p.startsWith(dir) || !Files.exists(p)) throw ApiException.notFound("Attachment");
      MediaType type = e.attachmentPath.endsWith(".pdf") ? MediaType.APPLICATION_PDF : e.attachmentPath.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
      return ResponseEntity.ok().contentType(type)
          .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(e.attachmentName, java.nio.charset.StandardCharsets.UTF_8).build().toString())
          .header("X-Content-Type-Options", "nosniff")
          .body(new FileSystemResource(p));
    }
  }
}
