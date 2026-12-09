package in.ashakiran.engagement;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.CurrentUser;
import in.ashakiran.common.Ids;
import in.ashakiran.common.RateLimiter;
import in.ashakiran.engagement.AppointmentService.BookingRequest;
import in.ashakiran.engagement.AvailabilityService.DayInfo;
import in.ashakiran.engagement.Model.Appointment;
import in.ashakiran.engagement.Model.AppointmentSettings;
import in.ashakiran.engagement.Model.BlockedDate;
import in.ashakiran.engagement.Model.SettingsRow;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

public final class AppointmentControllers {
  private AppointmentControllers() {}

  /** Visitor-facing booking API. */
  @RestController
  @RequestMapping("/public/appointments")
  public static class Public {
    private final AvailabilityService availability;
    private final AppointmentService service;
    private final RateLimiter bookLimiter;
    private final RateLimiter lookupLimiter = new RateLimiter(40, Duration.ofMinutes(10));

    public Public(AvailabilityService availability, AppointmentService service,
        @org.springframework.beans.factory.annotation.Value("${BOOKING_LIMIT_PER_HOUR:5}") int bookingsPerHour) {
      this.availability = availability;
      this.service = service;
      this.bookLimiter = new RateLimiter(Math.max(1, bookingsPerHour), Duration.ofHours(1));
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
      AppointmentSettings s = availability.settings();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("enabled", s.enabled);
      m.put("purposes", s.purposes);
      m.put("bookingWindowDays", s.bookingWindowDays);
      m.put("minNoticeHours", s.minNoticeHours);
      m.put("slotMinutes", s.slotMinutes);
      m.put("location", s.location);
      m.put("instructions", s.instructions);
      m.put("timeZone", availability.zone().getId());
      return m;
    }

    /** Day-by-day availability for a month, e.g. ?month=2026-12 */
    @GetMapping("/availability")
    public Map<String, Object> month(@RequestParam String month) {
      YearMonth ym;
      try { ym = YearMonth.parse(month); } catch (Exception e) { throw ApiException.badRequest("Use month=YYYY-MM."); }
      LocalDate today = LocalDate.now(availability.zone());
      if (ym.isBefore(YearMonth.from(today)) || ym.isAfter(YearMonth.from(today).plusMonths(12))) throw ApiException.badRequest("Month out of range.");
      List<DayInfo> days = availability.days(ym.atDay(1), ym.atEndOfMonth(), false, null);
      return Map.of("month", ym.toString(), "days", days);
    }

    @GetMapping("/slots")
    public DayInfo slots(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
      LocalDate today = LocalDate.now(availability.zone());
      if (date.isBefore(today) || date.isAfter(today.plusDays(400))) throw ApiException.badRequest("Date out of range.");
      return availability.day(date, null);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> book(@RequestBody Map<String, String> b, HttpServletRequest req) {
      if (b.get("bot-field") != null && !b.get("bot-field").isBlank()) return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("reference", Ids.reference("APT")));
      bookLimiter.check("book:" + RateLimiter.clientIp(req), "Too many booking attempts. Please try again later.");
      LocalDate date;
      try { date = LocalDate.parse(b.getOrDefault("date", "")); } catch (Exception e) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a date.", Map.of("date", "Choose a date."));
      }
      Appointment a = service.book(new BookingRequest(b.get("name"), b.get("mobile"), b.get("email"), b.get("district"), b.get("purpose"), b.get("notes"), date, b.get("slot")));
      return ResponseEntity.status(HttpStatus.CREATED).body(visitorView(a));
    }

    @GetMapping("/{ref}")
    public Map<String, Object> status(@PathVariable String ref, @RequestParam String mobile, HttpServletRequest req) {
      lookupLimiter.check("lookup:" + RateLimiter.clientIp(req), "Too many lookups. Please wait a few minutes.");
      return visitorView(service.findForVisitor(ref, mobile));
    }

    @PostMapping("/{ref}/cancel")
    public Map<String, Object> cancel(@PathVariable String ref, @RequestBody Map<String, String> b, HttpServletRequest req) {
      lookupLimiter.check("lookup:" + RateLimiter.clientIp(req), "Too many requests. Please wait a few minutes.");
      return visitorView(service.cancelByVisitor(ref, b.get("mobile")));
    }

    /** Only what the visitor needs — never staff notes. */
    static Map<String, Object> visitorView(Appointment a) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("reference", a.ref);
      m.put("name", a.name.split(" ")[0]);
      m.put("date", a.date);
      m.put("slot", a.slot);
      m.put("purpose", a.purpose);
      m.put("status", a.status);
      m.put("statusMessage", a.statusMessage);
      return m;
    }
  }

  /** Staff-facing appointment management. */
  @RestController
  @RequestMapping("/admin/appointments")
  public static class Admin {
    private final Appointment.Repo appointments;
    private final BlockedDate.Repo blocked;
    private final SettingsRow.Repo settingsRepo;
    private final AvailabilityService availability;
    private final AppointmentService service;

    public Admin(Appointment.Repo appointments, BlockedDate.Repo blocked, SettingsRow.Repo settingsRepo, AvailabilityService availability, AppointmentService service) {
      this.appointments = appointments;
      this.blocked = blocked;
      this.settingsRepo = settingsRepo;
      this.availability = availability;
      this.service = service;
    }

    /** List with a `conflict` reason when the day now has a programme or is blocked. */
    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) String status) {
      CurrentUser.require("manageAppointments");
      LocalDate today = LocalDate.now(availability.zone());
      LocalDate f = from == null ? today.minusDays(30) : from;
      LocalDate t = to == null ? today.plusDays(120) : to;
      if (t.isBefore(f) || f.plusDays(400).isBefore(t)) throw ApiException.badRequest("Invalid date range.");
      Map<LocalDate, String> conflicts = availability.conflictsBetween(f, t);
      List<Map<String, Object>> out = new ArrayList<>();
      for (Appointment a : appointments.findByDateBetweenOrderByDateAscSlotAsc(f, t)) {
        if (status != null && !status.isBlank() && !status.equals(a.status)) continue;
        out.add(adminView(a, Appointment.ACTIVE.contains(a.status) ? conflicts.get(a.date) : null));
      }
      return out;
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable String id) {
      CurrentUser.require("manageAppointments");
      Appointment a = appointments.findById(id).orElseThrow(() -> ApiException.notFound("Appointment"));
      return adminView(a, Appointment.ACTIVE.contains(a.status) ? availability.conflictsBetween(a.date, a.date).get(a.date) : null);
    }

    @PatchMapping("/{id}")
    public Map<String, Object> update(@PathVariable String id, @RequestBody Map<String, Object> patch) {
      CurrentUser.require("manageAppointments");
      Appointment a = service.adminUpdate(id, patch, CurrentUser.name());
      return adminView(a, Appointment.ACTIVE.contains(a.status) ? availability.conflictsBetween(a.date, a.date).get(a.date) : null);
    }

    /** How many active appointments fall on a date — the admin event form warns before scheduling a programme on it. */
    @GetMapping("/on-date")
    public Map<String, Object> onDate(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
      List<Appointment> list = appointments.findByDateBetweenAndStatusIn(date, date, Appointment.ACTIVE);
      return Map.of("date", date, "count", list.size());
    }

    /** Counters for the admin sidebar. */
    @GetMapping("/summary")
    public Map<String, Object> summary() {
      LocalDate today = LocalDate.now(availability.zone());
      List<Appointment> upcoming = appointments.findByDateBetweenAndStatusIn(today, today.plusDays(400), Appointment.ACTIVE);
      Map<LocalDate, String> conflicts = upcoming.isEmpty() ? Map.of() : availability.conflictsBetween(today, today.plusDays(400));
      long requested = upcoming.stream().filter((a) -> a.status.equals("requested")).count();
      long conflicting = upcoming.stream().filter((a) -> conflicts.containsKey(a.date)).count();
      return Map.of("requested", requested, "conflicts", conflicting, "upcoming", upcoming.size());
    }

    /** Availability calendar for staff (same rules as visitors). */
    @GetMapping("/availability")
    public Map<String, Object> month(@RequestParam String month) {
      CurrentUser.require("manageAppointments");
      YearMonth ym = YearMonth.parse(month);
      return Map.of("month", ym.toString(), "days", availability.days(ym.atDay(1), ym.atEndOfMonth(), false, null));
    }

    @GetMapping("/settings")
    public AppointmentSettings settings() {
      CurrentUser.require("manageAppointments");
      return availability.settings();
    }

    @PutMapping("/settings")
    @Transactional
    public AppointmentSettings saveSettings(@RequestBody AppointmentSettings s) {
      CurrentUser.require("manageSettings");
      Map<String, String> f = new LinkedHashMap<>();
      if (s.workingDays == null || s.workingDays.isEmpty() || s.workingDays.stream().anyMatch((d) -> d < 1 || d > 7)) f.put("workingDays", "Choose at least one working day.");
      if (s.slots == null || s.slots.isEmpty()) f.put("slots", "Add at least one time slot.");
      else {
        try { s.slots.forEach(LocalTime::parse); } catch (Exception e) { f.put("slots", "Use HH:mm for every slot."); }
        if (f.get("slots") == null) s.slots = s.slots.stream().distinct().sorted(Comparator.naturalOrder()).toList();
      }
      if (s.capacityPerSlot < 1 || s.capacityPerSlot > 50) f.put("capacityPerSlot", "Use 1–50.");
      if (s.bookingWindowDays < 1 || s.bookingWindowDays > 365) f.put("bookingWindowDays", "Use 1–365 days.");
      if (s.minNoticeHours < 0 || s.minNoticeHours > 240) f.put("minNoticeHours", "Use 0–240 hours.");
      if (s.slotMinutes < 5 || s.slotMinutes > 240) f.put("slotMinutes", "Use 5–240 minutes.");
      if (s.purposes == null || s.purposes.isEmpty()) f.put("purposes", "Add at least one purpose.");
      if (!f.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", f);
      SettingsRow row = settingsRepo.lockRow().orElseGet(SettingsRow::new);
      row.data = s;
      return settingsRepo.save(row).data;
    }

    @GetMapping("/blocked-dates")
    public List<BlockedDate> blockedDates() {
      CurrentUser.require("manageAppointments");
      LocalDate today = LocalDate.now(availability.zone());
      return blocked.findByDateBetweenOrderByDateAsc(today.minusDays(30), today.plusDays(730));
    }

    public record BlockBody(LocalDate date, String reason) {}

    @PostMapping("/blocked-dates")
    @Transactional
    public ResponseEntity<BlockedDate> block(@RequestBody BlockBody b) {
      CurrentUser.require("manageAppointments");
      if (b.date() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a date.", Map.of("date", "Choose a date."));
      if (b.reason() == null || b.reason().isBlank() || b.reason().length() > 140) throw new ApiException(HttpStatus.BAD_REQUEST, "Add a short reason.", Map.of("reason", "Add a short reason (max 140 characters)."));
      if (blocked.existsByDate(b.date())) throw ApiException.conflict("This date is already blocked.");
      BlockedDate d = new BlockedDate();
      d.id = Ids.newId("bd");
      d.date = b.date();
      d.reason = b.reason().trim();
      return ResponseEntity.status(HttpStatus.CREATED).body(blocked.save(d));
    }

    @DeleteMapping("/blocked-dates/{id}")
    public ResponseEntity<Void> unblock(@PathVariable String id) {
      CurrentUser.require("manageAppointments");
      blocked.deleteById(id);
      return ResponseEntity.noContent().build();
    }

    static Map<String, Object> adminView(Appointment a, String conflict) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", a.id);
      m.put("ref", a.ref);
      m.put("name", a.name);
      m.put("mobile", a.mobile);
      m.put("email", a.email);
      m.put("district", a.district);
      m.put("purpose", a.purpose);
      m.put("notes", a.notes);
      m.put("date", a.date);
      m.put("slot", a.slot);
      m.put("status", a.status);
      m.put("adminNote", a.adminNote);
      m.put("statusMessage", a.statusMessage);
      m.put("activity", a.activity);
      m.put("conflict", conflict);
      m.put("createdAt", a.createdAt);
      m.put("updatedAt", a.updatedAt);
      return m;
    }
  }
}
