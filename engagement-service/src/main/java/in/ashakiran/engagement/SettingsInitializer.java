package in.ashakiran.engagement;

import in.ashakiran.engagement.Model.SettingsRow;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the appointment settings row (default rules) on first start. */
@Component
public class SettingsInitializer implements ApplicationRunner {
  private final SettingsRow.Repo repo;

  public SettingsInitializer(SettingsRow.Repo repo) {
    this.repo = repo;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (!repo.existsById(1)) repo.save(new SettingsRow());
  }
}
