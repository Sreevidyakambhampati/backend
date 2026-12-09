package in.ashakiran.common;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/** Reads the signed-in admin from the JWT and checks role permissions (same map as the admin UI). */
public final class CurrentUser {
  private CurrentUser() {}

  public static final Map<String, Set<String>> PERMS = Map.of(
      "publishSocial", Set.of("super_admin", "publisher"),
      "approveWhatsapp", Set.of("super_admin"),
      "manageAdmins", Set.of("super_admin"),
      "manageSettings", Set.of("super_admin"),
      "editContent", Set.of("super_admin", "publisher", "editor"),
      "deleteContent", Set.of("super_admin", "publisher"),
      "handleEnquiries", Set.of("super_admin", "publisher", "editor", "agent"),
      "manageAppointments", Set.of("super_admin", "publisher", "agent"));

  private static Jwt jwt() {
    Authentication a = SecurityContextHolder.getContext().getAuthentication();
    if (a != null && a.getPrincipal() instanceof Jwt j) return j;
    throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED, "Please sign in.");
  }

  public static String id() { return jwt().getSubject(); }
  public static String name() { String n = jwt().getClaimAsString("name"); return n == null ? "Admin" : n; }
  public static String role() { return jwt().getClaimAsString("role"); }

  public static boolean can(String perm) {
    Set<String> roles = PERMS.get(perm);
    return roles != null && roles.contains(role());
  }

  /** Throws 403 unless the current user has at least one of the permissions. */
  public static void require(String... perms) {
    if (Arrays.stream(perms).noneMatch(CurrentUser::can)) throw ApiException.forbidden("You don't have permission to do this.");
  }
}
