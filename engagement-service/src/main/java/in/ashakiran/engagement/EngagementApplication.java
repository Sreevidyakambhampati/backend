package in.ashakiran.engagement;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "in.ashakiran")
@EnableJpaRepositories(considerNestedRepositories = true)
public class EngagementApplication {
  public static void main(String[] args) {
    SpringApplication.run(EngagementApplication.class, args);
  }
}
