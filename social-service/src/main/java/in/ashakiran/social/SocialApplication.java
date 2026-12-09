package in.ashakiran.social;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "in.ashakiran")
@EnableJpaRepositories(considerNestedRepositories = true)
@EnableScheduling
public class SocialApplication {
  public static void main(String[] args) {
    SpringApplication.run(SocialApplication.class, args);
  }
}
