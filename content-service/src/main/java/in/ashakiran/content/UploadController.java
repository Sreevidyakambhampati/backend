package in.ashakiran.content;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.common.Ids;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Image uploads stored on disk (UPLOAD_DIR; on the VPS a host directory bind-mounted into the container).
 * - Admin-only (editContent / publishSocial), max 15 MB, JPG/PNG/WEBP/GIF decided from the file BYTES, never the name.
 * - JPEG/PNG are decoded and re-encoded: removes EXIF (GPS) and anything appended to the image. Huge pixel counts are refused.
 * - Random file names; the original name is only kept as metadata. Files are written atomically (temp file + move).
 * - Metadata + relative path go into the `media` table.
 * - The returned URL is app.public-files-base + "/" + name. Production uses "/uploads" (served by Nginx on every host),
 *   so stored URLs survive a domain change. Development uses the gateway URL.
 */
@RestController
public class UploadController {
  private static final long MAX = 15L * 1024 * 1024;
  private static final long MAX_PIXELS = 40_000_000L; // ~ 8000 x 5000
  private final Path dir;
  private final String publicBase;
  private final MediaFile.Repo media;

  public UploadController(@Value("${app.upload-dir}") String dir, @Value("${app.public-files-base}") String publicBase, MediaFile.Repo media) throws IOException {
    this.dir = Path.of(dir).toAbsolutePath().normalize();
    Files.createDirectories(this.dir);
    this.publicBase = publicBase.replaceAll("/+$", "");
    this.media = media;
  }

  @PostMapping("/admin/uploads")
  public ResponseEntity<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) throws IOException {
    CurrentUser.require("editContent", "publishSocial");
    if (file.isEmpty()) throw ApiException.badRequest("Choose an image file.");
    if (file.getSize() > MAX) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "Images must be smaller than 15 MB.");
    byte[] bytes = file.getBytes();
    String ext = sniff(bytes);
    if (ext == null) throw ApiException.badRequest("Only JPG, PNG, WEBP or GIF images are allowed.");

    int[] size = dimensions(bytes); // null for WEBP (no decoder in the JDK); signature is still enforced
    if (size == null && !ext.equals("webp")) throw ApiException.badRequest("This image could not be read. Try a JPG or PNG file.");
    if (size != null && (long) size[0] * size[1] > MAX_PIXELS) throw ApiException.badRequest("This image is too large (max about 40 megapixels).");
    if (ext.equals("jpg") || ext.equals("png")) bytes = reencode(bytes, ext);

    String name = Ids.newId("f").substring(2) + "." + ext;
    Path target = dir.resolve(name).normalize();
    if (!target.getParent().equals(dir)) throw ApiException.badRequest("Invalid file name.");
    Path tmp = Files.createTempFile(dir, ".upload-", ".part");
    try {
      Files.write(tmp, bytes);
      // Temp files are created owner-only (0600); public images must be readable by the web server.
      try {
        Files.setPosixFilePermissions(tmp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
      } catch (UnsupportedOperationException ignored) { /* non-POSIX file system (local Windows dev) */ }
      Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(tmp);
    }

    MediaFile m = new MediaFile();
    m.id = Ids.newId("m");
    m.fileName = name;
    m.path = name;
    m.originalName = clean(file.getOriginalFilename());
    m.contentType = contentType(ext).toString();
    m.sizeBytes = bytes.length;
    if (size != null) { m.width = size[0]; m.height = size[1]; }
    m.uploadedBy = CurrentUser.name();
    media.save(m);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("url", publicBase + "/" + name);
    out.put("name", m.originalName == null ? name : m.originalName);
    out.put("id", m.id);
    out.put("path", m.path);
    out.put("width", m.width);
    out.put("height", m.height);
    out.put("sizeBytes", m.sizeBytes);
    return ResponseEntity.status(HttpStatus.CREATED).body(out);
  }

  /** Public read. In production Nginx serves /uploads directly; this endpoint remains for development and as a fallback. */
  @GetMapping("/files/{name:[a-z0-9]{12}\\.(?:jpg|png|webp|gif)}")
  public ResponseEntity<Resource> file(@PathVariable String name) {
    Path p = dir.resolve(name).normalize();
    if (!p.startsWith(dir) || !Files.isRegularFile(p)) throw ApiException.notFound("File");
    String ext = name.substring(name.lastIndexOf('.') + 1);
    return ResponseEntity.ok().contentType(contentType(ext))
        .cacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable())
        .header("X-Content-Type-Options", "nosniff")
        .header("Content-Security-Policy", "default-src 'none'; sandbox")
        .body(new FileSystemResource(p));
  }

  static MediaType contentType(String ext) {
    return switch (ext) {
      case "png" -> MediaType.IMAGE_PNG;
      case "gif" -> MediaType.IMAGE_GIF;
      case "webp" -> MediaType.parseMediaType("image/webp");
      default -> MediaType.IMAGE_JPEG;
    };
  }

  static String clean(String original) {
    if (original == null) return null;
    String base = original.replace('\\', '/');
    base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
    return base.length() > 200 ? base.substring(0, 200) : base;
  }

  static String sniff(byte[] b) {
    if (b.length < 12) return null;
    if ((b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8 && (b[2] & 0xff) == 0xFF) return "jpg";
    if ((b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
    if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "gif";
    if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "webp";
    return null;
  }

  /** Reads width/height from the header only (no full decode), so a "decompression bomb" is rejected cheaply. */
  static int[] dimensions(byte[] bytes) {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
      Iterator<ImageReader> it = ImageIO.getImageReaders(in);
      if (!it.hasNext()) return null;
      ImageReader r = it.next();
      try {
        r.setInput(in, true, true);
        return new int[] {r.getWidth(0), r.getHeight(0)};
      } finally {
        r.dispose();
      }
    } catch (IOException e) {
      return null;
    }
  }

  static byte[] reencode(byte[] bytes, String ext) {
    try {
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
      if (img == null) throw ApiException.badRequest("This image could not be read. Try a JPG or PNG file.");
      if (ext.equals("jpg") && img.getColorModel().hasAlpha()) {
        BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        rgb.createGraphics().drawImage(img, 0, 0, java.awt.Color.WHITE, null);
        img = rgb;
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      ImageIO.write(img, ext.equals("jpg") ? "jpeg" : "png", out);
      return out.toByteArray();
    } catch (IOException e) {
      throw ApiException.badRequest("This image could not be read. Try a JPG or PNG file.");
    }
  }
}
