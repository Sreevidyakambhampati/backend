import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.*;
import javax.imageio.stream.ImageOutputStream;

/**
 * Draws clearly-labelled SAMPLE illustrations (no real people, no real photos) for the demo content,
 * in the website's palette. Input: a TSV spec (key, kind, tone, category, title, subtitle). Output: key.jpg files.
 * Run:  java scripts/demo-images/SampleImages.java <spec.tsv> <outDir>
 */
public class SampleImages {
  record Palette(Color skyTop, Color skyBottom, Color ground, Color groundDark, Color figure) {}

  static Palette palette(String tone) {
    if (tone.contains("dark")) return new Palette(new Color(0x5B2730), new Color(0x3E1A21), new Color(0x2B1418), new Color(0x1F0E12), new Color(0x170A0D));
    if (tone.contains("warm")) return new Palette(new Color(0xF3E3CB), new Color(0xE2BF8E), new Color(0xC4A27A), new Color(0x9C7A52), new Color(0x6E5236));
    if (tone.contains("rose")) return new Palette(new Color(0xF0DCDA), new Color(0xD6AFAC), new Color(0xB38784), new Color(0x8E615E), new Color(0x6A4341));
    if (tone.contains("slate")) return new Palette(new Color(0xE6E8E8), new Color(0xC3C6C4), new Color(0xA9A39B), new Color(0x857E76), new Color(0x5E5852));
    return new Palette(new Color(0xEFE6D8), new Color(0xDCCAB0), new Color(0xB9A58D), new Color(0x947E64), new Color(0x6F5B47));
  }

  public static void main(String[] args) throws Exception {
    System.setProperty("java.awt.headless", "true");
    Path out = Path.of(args[1]);
    Files.createDirectories(out);
    int n = 0;
    for (String line : Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8)) {
      if (line.isBlank()) continue;
      String[] f = line.split("\t", -1);
      String key = f[0], kind = f[1], tone = f[2], cat = f[3], title = f[4], sub = f[5];
      BufferedImage img = switch (kind) {
        case "portrait" -> portrait(900, 1200, tone, key);
        case "cover" -> scene(1600, 700, tone, cat, key);
        case "poster" -> poster(1200, 800, tone, cat, title, sub, key);
        default -> tone.contains("person") ? people(1200, 800, tone, key) : scene(1200, 800, tone, cat, key);
      };
      label(img);
      write(img, out.resolve(key + ".jpg").toFile());
      n++;
    }
    System.out.println("generated " + n + " images in " + out);
  }

  static Graphics2D g(BufferedImage img) {
    Graphics2D g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    return g;
  }

  static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
  static Color mix(Color a, Color b, double t) {
    return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t), (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
  }

  /* ---------- outdoor / event scenes ---------- */
  static BufferedImage scene(int w, int h, String tone, String cat, String key) {
    Random r = new Random(key.hashCode());
    Palette p = palette(tone);
    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = g(img);
    int horizon = (int) (h * (0.55 + r.nextDouble() * 0.08));
    g.setPaint(new GradientPaint(0, 0, p.skyTop(), 0, horizon, p.skyBottom()));
    g.fillRect(0, 0, w, horizon);
    // sun glow
    int sx = (int) (w * (0.15 + r.nextDouble() * 0.7)), sy = (int) (horizon * (0.25 + r.nextDouble() * 0.3));
    g.setPaint(new RadialGradientPaint(sx, sy, h * 0.45f, new float[] {0f, 0.15f, 1f}, new Color[] {alpha(Color.WHITE, 230), alpha(new Color(0xFFF1D6), 150), alpha(Color.WHITE, 0)}));
    g.fillRect(0, 0, w, h);
    // layered hills
    for (int layer = 0; layer < 3; layer++) {
      Color c = mix(p.skyBottom(), p.ground(), 0.35 + layer * 0.25);
      g.setColor(c);
      Path2D hill = new Path2D.Double();
      int base = horizon - 30 + layer * 22;
      hill.moveTo(0, h);
      hill.lineTo(0, base);
      for (int x = 0; x <= w; x += w / 6) hill.quadTo(x + w / 12.0, base - 30 - r.nextInt(70) + layer * 10, x + w / 6.0, base - r.nextInt(25));
      hill.lineTo(w, h);
      hill.closePath();
      g.fill(hill);
    }
    g.setPaint(new GradientPaint(0, horizon, p.ground(), 0, h, p.groundDark()));
    g.fillRect(0, horizon + 40, w, h);

    String c = cat.toLowerCase(Locale.ROOT);
    if (c.contains("health") || c.contains("service") || c.contains("welfare")) tent(g, w, horizon, p, r);
    else if (c.contains("environment") || c.contains("clean") || c.contains("nature")) trees(g, w, horizon, p, r);
    else if (c.contains("education") || c.contains("youth") || c.contains("school") || c.contains("women")) building(g, w, horizon, p, r);
    else stage(g, w, horizon, p, r);
    crowd(g, w, h, horizon, p, r);
    g.dispose();
    return img;
  }

  static void stage(Graphics2D g, int w, int horizon, Palette p, Random r) {
    int sw = (int) (w * 0.42), sx = (w - sw) / 2 + r.nextInt(w / 8) - w / 16, top = horizon - (int) (w * 0.16);
    g.setColor(mix(p.figure(), new Color(0x70232F), 0.55));
    g.fillRect(sx, top, sw, (int) (w * 0.03)); // banner
    g.setColor(alpha(new Color(0xD4B477), 220));
    g.fillRect(sx + sw / 6, top + (int) (w * 0.009), sw * 2 / 3, (int) (w * 0.012));
    g.setColor(alpha(p.figure(), 200));
    g.fillRect(sx, top, (int) (w * 0.008), horizon - top + 40);
    g.fillRect(sx + sw - (int) (w * 0.008), top, (int) (w * 0.008), horizon - top + 40);
    g.setColor(mix(p.groundDark(), p.figure(), 0.5));
    g.fillRect(sx - 10, horizon + 10, sw + 20, (int) (w * 0.03)); // platform
    g.setColor(p.figure());
    int px = sx + sw / 2;
    g.fillRoundRect(px - 18, horizon - 50, 36, 60, 8, 8); // podium
    person(g, px + 45, horizon - 20, w * 0.022, p.figure());
  }

  static void tent(Graphics2D g, int w, int horizon, Palette p, Random r) {
    int tw = (int) (w * 0.36), tx = (w - tw) / 2 + r.nextInt(w / 6) - w / 12, top = horizon - (int) (w * 0.13);
    Path2D roof = new Path2D.Double();
    roof.moveTo(tx - 20, top + w * 0.05);
    roof.lineTo(tx + tw / 2.0, top);
    roof.lineTo(tx + tw + 20, top + w * 0.05);
    roof.closePath();
    g.setColor(new Color(0xF7F4EF));
    g.fill(roof);
    g.setColor(alpha(new Color(0x70232F), 200));
    for (int i = 0; i < 6; i++) g.fillRect(tx - 20 + i * (tw + 40) / 6, (int) (top + w * 0.05), (tw + 40) / 12, 14);
    g.setColor(alpha(p.figure(), 210));
    g.fillRect(tx, (int) (top + w * 0.05), 6, horizon - top);
    g.fillRect(tx + tw - 6, (int) (top + w * 0.05), 6, horizon - top);
    g.setColor(new Color(0xF7F4EF));
    g.fillRect(tx + tw / 4, horizon - 18, tw / 2, 30); // table
  }

  static void trees(Graphics2D g, int w, int horizon, Palette p, Random r) {
    for (int i = 0; i < 9; i++) {
      int x = r.nextInt(w), s = 40 + r.nextInt(70);
      g.setColor(mix(p.groundDark(), p.figure(), 0.6));
      g.fillRect(x - 5, horizon - s / 2, 10, s);
      g.setColor(mix(new Color(0x5E7A4A), p.ground(), 0.35 + r.nextDouble() * 0.2));
      g.fill(new Ellipse2D.Double(x - s * 0.7, horizon - s * 1.6, s * 1.4, s * 1.3));
    }
  }

  static void building(Graphics2D g, int w, int horizon, Palette p, Random r) {
    int bw = (int) (w * 0.5), bx = (w - bw) / 2 + r.nextInt(w / 8) - w / 16, bh = (int) (w * 0.15);
    g.setColor(new Color(0xF2EBE0));
    g.fillRect(bx, horizon - bh, bw, bh + 30);
    g.setColor(alpha(new Color(0x70232F), 210));
    g.fillRect(bx - 10, horizon - bh - 14, bw + 20, 16);
    g.setColor(alpha(p.figure(), 120));
    int cols = 7;
    for (int i = 0; i < cols; i++) for (int j = 0; j < 2; j++)
      g.fillRect(bx + 18 + i * (bw - 36) / cols, horizon - bh + 18 + j * bh / 2, (bw - 36) / cols - 16, bh / 4);
  }

  static void crowd(Graphics2D g, int w, int h, int horizon, Palette p, Random r) {
    for (int row = 0; row < 3; row++) {
      double s = w * (0.018 + row * 0.012);
      int y = horizon + 60 + row * (int) ((h - horizon) * 0.22);
      Color c = mix(p.figure(), p.groundDark(), 0.3 - row * 0.12);
      for (double x = -s + r.nextInt((int) s); x < w + s; x += s * (2.1 + r.nextDouble() * 0.9)) {
        if (r.nextDouble() < 0.12) continue;
        person(g, (int) x, y + r.nextInt(12), s, c);
      }
    }
  }

  static void person(Graphics2D g, int cx, int baseY, double s, Color c) {
    g.setColor(c);
    g.fill(new Ellipse2D.Double(cx - s * 0.45, baseY - s * 2.6, s * 0.9, s * 0.95));
    g.fill(new RoundRectangle2D.Double(cx - s * 0.75, baseY - s * 1.65, s * 1.5, s * 2.4, s * 0.9, s * 0.9));
  }

  /* ---------- people (no faces) ---------- */
  static BufferedImage people(int w, int h, String tone, String key) {
    Random r = new Random(key.hashCode());
    Palette p = palette(tone);
    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = g(img);
    g.setPaint(new GradientPaint(0, 0, p.skyTop(), w, h, p.ground()));
    g.fillRect(0, 0, w, h);
    for (int i = 0; i < 26; i++) { // bokeh
      int d = 40 + r.nextInt(160);
      g.setColor(alpha(Color.WHITE, 20 + r.nextInt(60)));
      g.fill(new Ellipse2D.Double(r.nextInt(w), r.nextInt(h * 2 / 3), d, d));
    }
    int count = 1 + r.nextInt(3);
    for (int i = 0; i < count; i++) {
      double s = h * (0.17 - i * 0.025);
      int cx = (int) (w * (count == 1 ? 0.5 : 0.3 + 0.4 * i / (count - 1.0)));
      Color c = mix(p.figure(), p.groundDark(), 0.15 * i);
      g.setColor(c);
      g.fill(new Ellipse2D.Double(cx - s * 0.55, h - s * 3.3, s * 1.1, s * 1.25));
      g.fill(new RoundRectangle2D.Double(cx - s * 1.25, h - s * 1.95, s * 2.5, s * 2.4, s * 1.4, s * 1.4));
    }
    g.setPaint(new GradientPaint(0, h * 0.6f, alpha(Color.BLACK, 0), 0, h, alpha(Color.BLACK, 60)));
    g.fillRect(0, 0, w, h);
    g.dispose();
    return img;
  }

  static BufferedImage portrait(int w, int h, String tone, String key) {
    Palette p = palette("warm");
    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = g(img);
    g.setPaint(new GradientPaint(0, 0, new Color(0xF3E8DA), 0, h, new Color(0xCDB394)));
    g.fillRect(0, 0, w, h);
    g.setPaint(new RadialGradientPaint(w * 0.7f, h * 0.15f, w * 0.9f, new float[] {0f, 1f}, new Color[] {alpha(Color.WHITE, 170), alpha(Color.WHITE, 0)}));
    g.fillRect(0, 0, w, h);
    double s = w * 0.2;
    g.setPaint(new GradientPaint(0, (float) (h * 0.3), new Color(0x9C8169), 0, h, new Color(0x6F5843)));
    g.fill(new Ellipse2D.Double(w / 2.0 - s * 0.95, h * 0.24, s * 1.9, s * 2.3));
    g.fill(new RoundRectangle2D.Double(w / 2.0 - s * 2.1, h * 0.62, s * 4.2, h * 0.5, s * 2, s * 2));
    g.setColor(alpha(new Color(0x70232F), 200)); // saree drape hint
    Path2D d = new Path2D.Double();
    d.moveTo(w / 2.0 + s * 0.2, h * 0.64);
    d.quadTo(w / 2.0 + s * 1.6, h * 0.72, w / 2.0 + s * 1.0, h);
    d.lineTo(w / 2.0 + s * 2.1, h);
    d.quadTo(w / 2.0 + s * 2.0, h * 0.7, w / 2.0 + s * 0.6, h * 0.62);
    d.closePath();
    g.fill(d);
    g.setColor(alpha(new Color(0xD4B477), 230));
    g.setStroke(new BasicStroke(10));
    g.draw(new Line2D.Double(w / 2.0 + s * 0.7, h * 0.66, w / 2.0 + s * 1.5, h));
    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
    g.setColor(alpha(new Color(0x45141D), 170));
    String t = "Replace with the official portrait";
    g.drawString(t, (w - g.getFontMetrics().stringWidth(t)) / 2, 90);
    g.dispose();
    return img;
  }

  /* ---------- event poster ---------- */
  static BufferedImage poster(int w, int h, String tone, String cat, String title, String sub, String key) {
    BufferedImage bg = scene(w, h, tone, cat, key);
    Graphics2D g = g(bg);
    g.setPaint(new GradientPaint(0, 0, alpha(new Color(0x45141D), 235), w * 0.62f, 0, alpha(new Color(0x45141D), 40)));
    g.fillRect(0, 0, w, h);
    g.setColor(new Color(0xD4B477));
    g.setStroke(new BasicStroke(3));
    g.drawRect(28, 28, w - 56, h - 56);
    int x = 80;
    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
    g.drawString(cat.toUpperCase(Locale.ROOT), x, 140);
    g.fillRect(x, 160, 70, 3);
    g.setColor(Color.WHITE);
    g.setFont(new Font(Font.SERIF, Font.PLAIN, 68));
    int y = 250;
    for (String ln : wrap(g.getFontMetrics(), title, (int) (w * 0.55))) { g.drawString(ln, x, y); y += 78; }
    g.setColor(new Color(0xF1E7D1));
    g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 28));
    for (String part : sub.split(" \\| ")) { y += 14; g.drawString(part, x, y + 30); y += 36; }
    g.dispose();
    return bg;
  }

  static List<String> wrap(FontMetrics fm, String text, int max) {
    List<String> out = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String word : text.split(" ")) {
      String next = line.length() == 0 ? word : line + " " + word;
      if (fm.stringWidth(next) > max && line.length() > 0) { out.add(line.toString()); line = new StringBuilder(word); }
      else line = new StringBuilder(next);
    }
    if (line.length() > 0) out.add(line.toString());
    return out.size() > 3 ? out.subList(0, 3) : out;
  }

  static void label(BufferedImage img) {
    Graphics2D g = g(img);
    int fs = Math.max(16, img.getWidth() / 60);
    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, fs));
    String t = "SAMPLE IMAGE";
    int tw = g.getFontMetrics().stringWidth(t), pad = fs / 2;
    int x = img.getWidth() - tw - pad * 2 - fs, y = img.getHeight() - fs * 2 - pad;
    g.setColor(alpha(Color.WHITE, 190));
    g.fillRoundRect(x, y, tw + pad * 2, fs + pad * 2, fs, fs);
    g.setColor(new Color(0x45141D));
    g.drawString(t, x + pad, y + pad + fs - fs / 6);
    g.dispose();
  }

  static void write(BufferedImage img, File f) throws IOException {
    ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
    ImageWriteParam p = w.getDefaultWriteParam();
    p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
    p.setCompressionQuality(0.86f);
    try (ImageOutputStream out = ImageIO.createImageOutputStream(f)) {
      w.setOutput(out);
      w.write(null, new IIOImage(img, null, null), p);
    } finally {
      w.dispose();
    }
  }
}
