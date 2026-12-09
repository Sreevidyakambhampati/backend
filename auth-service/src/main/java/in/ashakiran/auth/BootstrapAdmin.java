package in.ashakiran.auth;

import in.ashakiran.common.Ids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the first Super Admin when the user table is empty, from BOOTSTRAP_ADMIN_* environment variables.
 * Nothing is created if they are missing. Two-factor set-up happens at that admin's first sign-in.
 */
@Component
public class BootstrapAdmin implements ApplicationRunner {
  private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);
  private final AdminUser.Repo users;
  private final AuthService auth;
  private final String email;
  private final String password;
  private final String name;

  public BootstrapAdmin(AdminUser.Repo users, AuthService auth,
      @Value("${app.bootstrap.email:}") String email, @Value("${app.bootstrap.password:}") String password,
      @Value("${app.bootstrap.name:Super Admin}") String name) {
    this.users = users;
    this.auth = auth;
    this.email = email;
    this.password = password;
    this.name = name;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (users.count() > 0) return;
    if (email.isBlank() || password.isBlank()) {
      log.warn("No admin users exist. Set BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD to create the first Super Admin.");
      return;
    }
    AuthService.checkPasswordStrength(password);
    AdminUser u = new AdminUser();
    u.id = Ids.newId("adm");
    u.name = name;
    u.email = email.trim().toLowerCase();
    u.role = "super_admin";
    u.status = "active";
    u.passwordHash = auth.hash(password);
    users.save(u);
    log.info("Created first Super Admin {}. Two-factor set-up will be shown at first sign-in.", u.email);
  }
}
