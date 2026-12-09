package in.ashakiran.engagement;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.InternalClient;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Reads her published programmes from content-service.
 * FAILS CLOSED: if the schedule cannot be read, booking is refused rather than risking a clash with a programme.
 */
@Component
public class ScheduleClient {
  private static final Logger log = LoggerFactory.getLogger(ScheduleClient.class);
  private final RestClient client;

  public ScheduleClient(@Value("${app.content-service-url}") String url, @Value("${app.internal-token}") String token) {
    this.client = InternalClient.create(url, token);
  }

  public record EventDay(LocalDate date, String id, String title, String startTime, String endTime, String venue, String city) {}

  /** Programmes by date (first programme of each day). */
  public Map<LocalDate, EventDay> programmeDays(LocalDate from, LocalDate to) {
    try {
      List<EventDay> days = client.get()
          .uri((u) -> u.path("/internal/events/days").queryParam("from", from).queryParam("to", to).build())
          .retrieve()
          .body(new ParameterizedTypeReference<List<EventDay>>() {});
      Map<LocalDate, EventDay> map = new LinkedHashMap<>();
      if (days != null) days.forEach((d) -> map.putIfAbsent(d.date(), d));
      return map;
    } catch (Exception e) {
      log.error("Could not read the programme schedule from content-service: {}", e.getMessage());
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "We can't confirm her schedule right now, so booking is paused. Please try again in a few minutes.");
    }
  }
}
