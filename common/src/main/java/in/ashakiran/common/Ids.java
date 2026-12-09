package in.ashakiran.common;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Year;
import java.util.Locale;

public final class Ids {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final char[] ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789".toCharArray();

  private Ids() {}

  /** Short, URL-safe, random id such as "e_k3m9x2p7q4". */
  public static String newId(String prefix) {
    StringBuilder sb = new StringBuilder(prefix).append('_');
    for (int i = 0; i < 12; i++) sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
    return sb.toString();
  }

  /** Human reference such as VAK-2026-04812. */
  public static String reference(String prefix) {
    return String.format("%s-%d-%05d", prefix, Year.now().getValue(), RANDOM.nextInt(100000));
  }

  public static String randomSecret(int length) {
    String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#%";
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < length; i++) sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
    return sb.toString();
  }

  public static String slugify(String s) {
    if (s == null) return "item";
    String n = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
        .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    if (n.length() > 70) n = n.substring(0, 70).replaceAll("-+$", "");
    return n.isEmpty() ? "item" : n;
  }
}
