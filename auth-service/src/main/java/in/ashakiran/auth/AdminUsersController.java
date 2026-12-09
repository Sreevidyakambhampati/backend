package in.ashakiran.auth;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.common.Ids;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin user management. Listing is open to every signed-in admin (needed for assigning enquiries); changes need Super Admin. */
@RestController
@RequestMapping("/admin/users")
public class AdminUsersController {
  private static final String ROLES = "super_admin|publisher|editor|agent";
  private final AdminUser.Repo users;
  private final AuthService auth;

  public AdminUsersController(AdminUser.Repo users, AuthService auth) {
    this.users = users;
    this.auth = auth;
  }

  public record CreateBody(@NotBlank @Size(max = 60) String name, @NotBlank @Email String email,
      @NotBlank @Pattern(regexp = ROLES, message = "Choose a valid role.") String role) {}

  public record UpdateBody(@Size(min = 2, max = 60) String name, @Email String email,
      @Pattern(regexp = ROLES, message = "Choose a valid role.") String role,
      @Pattern(regexp = "active|invited|disabled", message = "Choose a valid status.") String status) {}

  @GetMapping
  public List<AdminUser> list() {
    return users.findAll().stream().sorted(Comparator.comparing((AdminUser u) -> u.createdAt)).toList();
  }

  @PostMapping
  @Transactional
  public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody CreateBody b) {
    CurrentUser.require("manageAdmins");
    if (users.findByEmailIgnoreCase(b.email().trim()).isPresent()) {
      throw new ApiException(HttpStatus.CONFLICT, "This email already has an account.", Map.of("email", "This email already has an account."));
    }
    AdminUser u = new AdminUser();
    u.id = Ids.newId("adm");
    u.name = b.name().trim();
    u.email = b.email().trim().toLowerCase();
    u.role = b.role();
    u.status = "invited";
    users.save(u);
    return ResponseEntity.status(HttpStatus.CREATED).body(withLink(u, auth.inviteLink(u)));
  }

  @PutMapping("/{id}")
  @Transactional
  public AdminUser update(@PathVariable String id, @Valid @RequestBody UpdateBody b) {
    CurrentUser.require("manageAdmins");
    AdminUser u = find(id);
    boolean self = u.id.equals(CurrentUser.id());
    if (b.role() != null && !b.role().equals(u.role)) {
      if (self) throw ApiException.badRequest("You can't change your own role.");
      guardLastSuperAdmin(u);
      u.role = b.role();
    }
    if (b.status() != null && !b.status().equals(u.status)) {
      if (self) throw ApiException.badRequest("You can't change your own status.");
      if ("disabled".equals(b.status())) guardLastSuperAdmin(u);
      u.status = b.status();
    }
    if (b.name() != null) u.name = b.name().trim();
    if (b.email() != null && !b.email().equalsIgnoreCase(u.email)) {
      if (users.findByEmailIgnoreCase(b.email().trim()).isPresent()) throw ApiException.conflict("This email already has an account.");
      u.email = b.email().trim().toLowerCase();
    }
    return users.save(u);
  }

  /** New invitation / password link, e.g. when the first one expired. */
  @PostMapping("/{id}/invite-link")
  @Transactional
  public Map<String, Object> newLink(@PathVariable String id) {
    CurrentUser.require("manageAdmins");
    AdminUser u = find(id);
    return withLink(u, auth.inviteLink(u));
  }

  /** Clears two-factor so the user enrols a new authenticator at next sign-in (lost phone). */
  @PostMapping("/{id}/reset-mfa")
  @Transactional
  public AdminUser resetMfa(@PathVariable String id) {
    CurrentUser.require("manageAdmins");
    AdminUser u = find(id);
    u.totpSecret = null;
    u.totpConfirmed = false;
    u.lastTotpStep = 0;
    return users.save(u);
  }

  @DeleteMapping("/{id}")
  @Transactional
  public ResponseEntity<Void> delete(@PathVariable String id) {
    CurrentUser.require("manageAdmins");
    AdminUser u = find(id);
    if (u.id.equals(CurrentUser.id())) throw ApiException.badRequest("You can't remove your own account.");
    guardLastSuperAdmin(u);
    users.delete(u);
    return ResponseEntity.noContent().build();
  }

  private void guardLastSuperAdmin(AdminUser u) {
    if ("super_admin".equals(u.role) && "active".equals(u.status) && users.countByRoleAndStatus("super_admin", "active") <= 1) {
      throw ApiException.badRequest("At least one active Super Admin is required.");
    }
  }

  private AdminUser find(String id) {
    return users.findById(id).orElseThrow(() -> ApiException.notFound("Admin user"));
  }

  private static Map<String, Object> withLink(AdminUser u, String link) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", u.id);
    m.put("name", u.name);
    m.put("email", u.email);
    m.put("role", u.role);
    m.put("status", u.status);
    m.put("twoFactor", u.totpConfirmed);
    m.put("lastActive", u.lastActive);
    m.put("createdAt", u.createdAt);
    m.put("inviteLink", link);
    return m;
  }
}
