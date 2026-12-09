package in.ashakiran.engagement;

import in.ashakiran.engagement.Model.Appointment;
import in.ashakiran.engagement.Model.AppointmentSettings;
import in.ashakiran.engagement.Model.BlockedDate;
import in.ashakiran.engagement.Model.SettingsRow;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Decides which days and slots can be booked.
 * A day is unavailable when: it is in the past or beyond the booking window, it is not a working day,
 * an admin blocked it (holiday / travel), or SHE HAS A PUBLISHED PROGRAMME THAT DAY.
 */
@Service
public class AvailabilityService {
  private final SettingsRow.Repo settingsRepo;
  private final BlockedDate.Repo blocked;
  private final Appointment.Repo appointments;
  private final ScheduleClient schedule;
  private final ZoneId zone;

  public AvailabilityService(SettingsRow.Repo settingsRepo, BlockedDate.Repo blocked, Appointment.Repo appointments,
      ScheduleClient schedule, @Value("${app.time-zone:Asia/Kolkata}") String zone) {
    this.settingsRepo = settingsRepo;
    this.blocked = blocked;
    this.appointments = appointments;
    this.schedule = schedule;
    this.zone = ZoneId.of(zone);
  }

  public ZoneId zone() { return zone; }

  public AppointmentSettings settings() {
    return settingsRepo.findById(1).map((r) -> r.data).orElseGet(AppointmentSettings::new);
  }

  public record SlotInfo(String time, int remaining, boolean available) {}

  public record DayInfo(LocalDate date, String status, String reason, int freeSlots, List<SlotInfo> slots) {}

  /** Status for every day in [from, to]. status: available | full | programme | holiday | closed | past | unavailable */
  public List<DayInfo> days(LocalDate from, LocalDate to, boolean withSlots, String excludeAppointmentId) {
    AppointmentSettings s = settings();
    Map<LocalDate, ScheduleClient.EventDay> programmes = schedule.programmeDays(from, to);
    Map<LocalDate, String> holidays = blocked.findByDateBetweenOrderByDateAsc(from, to).stream()
        .collect(Collectors.toMap((b) -> b.date, (b) -> b.reason, (a, b) -> a));
    Map<LocalDate, Map<String, Long>> taken = new HashMap<>();
    for (Appointment a : appointments.findByDateBetweenAndStatusIn(from, to, Appointment.ACTIVE)) {
      if (a.id.equals(excludeAppointmentId)) continue;
      taken.computeIfAbsent(a.date, (d) -> new HashMap<>()).merge(a.slot, 1L, Long::sum);
    }

    ZonedDateTime now = ZonedDateTime.now(zone);
    LocalDate today = now.toLocalDate();
    LocalDate lastBookable = today.plusDays(s.bookingWindowDays);
    LocalDateTime earliestSlot = now.toLocalDateTime().plusHours(s.minNoticeHours);

    List<DayInfo> out = new ArrayList<>();
    for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
      ScheduleClient.EventDay programme = programmes.get(d);
      String status;
      String reason = "";
      if (d.isBefore(today)) {
        status = "past";
      } else if (programme != null) {
        status = "programme";
        reason = "She has a public programme on this day: " + programme.title();
      } else if (holidays.containsKey(d)) {
        status = "holiday";
        reason = holidays.get(d);
      } else if (!s.enabled) {
        status = "unavailable";
        reason = "Online booking is paused.";
      } else if (!s.workingDays.contains(d.getDayOfWeek().getValue())) {
        status = "closed";
        reason = "The office does not take appointments on this day.";
      } else if (d.isAfter(lastBookable)) {
        status = "unavailable";
        reason = "Bookings open " + s.bookingWindowDays + " days in advance.";
      } else {
        status = "available";
      }

      List<SlotInfo> slots = new ArrayList<>();
      int free = 0;
      if (status.equals("available")) {
        Map<String, Long> used = taken.getOrDefault(d, Map.of());
        for (String t : s.slots) {
          int remaining = (int) Math.max(0, s.capacityPerSlot - used.getOrDefault(t, 0L));
          boolean ok = remaining > 0 && LocalDateTime.of(d, LocalTime.parse(t)).isAfter(earliestSlot);
          if (ok) free++;
          slots.add(new SlotInfo(t, ok ? remaining : 0, ok));
        }
        if (free == 0) {
          status = "full";
          reason = "All slots on this day are taken.";
        }
      }
      out.add(new DayInfo(d, status, reason, free, withSlots ? slots : List.of()));
    }
    return out;
  }

  public DayInfo day(LocalDate date, String excludeAppointmentId) {
    return days(date, date, true, excludeAppointmentId).get(0);
  }

  /** Dates in a range on which she has a programme or the office is blocked (for admin conflict flags). */
  public Map<LocalDate, String> conflictsBetween(LocalDate from, LocalDate to) {
    Map<LocalDate, String> m = new LinkedHashMap<>();
    blocked.findByDateBetweenOrderByDateAsc(from, to).forEach((b) -> m.put(b.date, "Blocked: " + b.reason));
    schedule.programmeDays(from, to).forEach((d, e) -> m.put(d, "Programme: " + e.title()));
    return m;
  }

  public static <T> Map<String, T> index(List<T> list, Function<T, String> key) {
    return list.stream().collect(Collectors.toMap(key, (x) -> x, (a, b) -> a, LinkedHashMap::new));
  }
}
