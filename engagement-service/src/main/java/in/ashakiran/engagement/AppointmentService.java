package in.ashakiran.engagement;

import in.ashakiran.common.ApiException;
import in.ashakiran.common.Ids;
import in.ashakiran.engagement.AvailabilityService.DayInfo;
import in.ashakiran.engagement.AvailabilityService.SlotInfo;
import in.ashakiran.engagement.Model.Appointment;
import in.ashakiran.engagement.Model.AppointmentSettings;
import in.ashakiran.engagement.Model.SettingsRow;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppointmentService {
  private final Appointment.Repo appointments;
  private final SettingsRow.Repo settingsRepo;
  private final AvailabilityService availability;

  public AppointmentService(Appointment.Repo appointments, SettingsRow.Repo settingsRepo, AvailabilityService availability) {
    this.appointments = appointments;
    this.settingsRepo = settingsRepo;
    this.availability = availability;
  }

  public record BookingRequest(String name, String mobile, String email, String district, String purpose, String notes, LocalDate date, String slot) {}

  /** Last 10 digits, so "+91 98480 12345" and "9848012345" match. */
  public static String normaliseMobile(String m) {
    String d = m == null ? "" : m.replaceAll("\\D", "");
    return d.length() > 10 ? d.substring(d.length() - 10) : d;
  }

  public static Map<String, String> validate(BookingRequest r, AppointmentSettings s) {
    Map<String, String> f = new LinkedHashMap<>();
    if (r.name() == null || r.name().trim().length() < 2 || r.name().length() > 80) f.put("name", "Enter your full name.");
    if (normaliseMobile(r.mobile()).length() != 10) f.put("mobile", "Enter a valid 10-digit mobile number.");
    if (r.email() != null && !r.email().isBlank() && !r.email().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) f.put("email", "Enter a valid email or leave it empty.");
    if (r.purpose() == null || r.purpose().isBlank() || r.purpose().length() > 60) f.put("purpose", "Choose the purpose of the meeting.");
    if (r.notes() != null && r.notes().length() > 1000) f.put("notes", "Keep the note under 1000 characters.");
    if (r.district() != null && r.district().length() > 60) f.put("district", "Too long.");
    if (r.date() == null) f.put("date", "Choose a date.");
    if (r.slot() == null || !s.slots.contains(r.slot())) f.put("slot", "Choose a time slot.");
    return f;
  }

  /**
   * Books a slot. Runs while holding a row lock on the settings row, so two people cannot take the last place
   * in the same slot at the same time. The programme schedule is re-checked here, server-side.
   */
  @Transactional
  public Appointment book(BookingRequest r) {
    SettingsRow row = settingsRepo.lockRow().orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Booking is not set up yet."));
    AppointmentSettings s = row.data;
    Map<String, String> errors = validate(r, s);
    if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", errors);

    DayInfo day = availability.day(r.date(), null);
    ensureBookable(day, r.slot());

    String mobile = normaliseMobile(r.mobile());
    if (!appointments.findByMobileAndDateAndStatusIn(mobile, r.date(), Appointment.ACTIVE).isEmpty()) {
      throw ApiException.conflict("You already have an appointment request on this day. Check its status with your reference number.");
    }

    Appointment a = new Appointment();
    a.id = Ids.newId("apt");
    do { a.ref = Ids.reference("APT"); } while (appointments.existsByRef(a.ref));
    a.name = r.name().trim();
    a.mobile = mobile;
    a.email = r.email() == null ? "" : r.email().trim();
    a.district = r.district() == null ? "" : r.district().trim();
    a.purpose = r.purpose().trim();
    a.notes = r.notes() == null ? "" : r.notes().trim();
    a.date = r.date();
    a.slot = r.slot();
    a.status = "requested";
    a.statusMessage = "Your request has been received. The office will confirm it.";
    a.activity.add(Model.entry("Requested online"));
    return appointments.save(a);
  }

  static void ensureBookable(DayInfo day, String slot) {
    if (!day.status().equals("available")) {
      String msg = switch (day.status()) {
        case "programme" -> "She has a public programme on this day, so appointments are not available. Please choose another date.";
        case "holiday" -> "The office is closed on this day (" + day.reason() + "). Please choose another date.";
        case "closed" -> "Appointments are not available on this day of the week.";
        case "full" -> "All slots on this day are taken. Please choose another date.";
        case "past" -> "This date has passed.";
        default -> day.reason().isBlank() ? "This date is not available." : day.reason();
      };
      throw new ApiException(HttpStatus.CONFLICT, msg, Map.of("date", msg));
    }
    SlotInfo s = day.slots().stream().filter((x) -> x.time().equals(slot)).findFirst().orElse(null);
    if (s == null || !s.available()) {
      throw new ApiException(HttpStatus.CONFLICT, "That time slot is no longer available. Please pick another.", Map.of("slot", "No longer available."));
    }
  }

  private static final Set<String> STATUSES = Set.of("requested", "confirmed", "rejected", "cancelled", "completed", "no_show");

  /** Staff update: status, notes, message to the visitor, or a reschedule (date + slot, re-validated). */
  @Transactional
  public Appointment adminUpdate(String id, Map<String, Object> patch, String by) {
    settingsRepo.lockRow();
    Appointment a = appointments.findById(id).orElseThrow(() -> ApiException.notFound("Appointment"));

    Object newDate = patch.get("date");
    Object newSlot = patch.get("slot");
    if (newDate != null || newSlot != null) {
      LocalDate d = newDate == null ? a.date : LocalDate.parse(newDate.toString());
      String slot = newSlot == null ? a.slot : newSlot.toString();
      if (!d.equals(a.date) || !slot.equals(a.slot)) {
        ensureBookable(availability.day(d, a.id), slot);
        a.activity.add(Model.entry("Rescheduled from " + a.date + " " + a.slot + " to " + d + " " + slot + " by " + by));
        a.date = d;
        a.slot = slot;
      }
    }
    if (patch.get("status") instanceof String st && !st.equals(a.status)) {
      if (!STATUSES.contains(st)) throw ApiException.badRequest("Unknown status.");
      if (st.equals("confirmed")) {
        DayInfo day = availability.day(a.date, a.id);
        if (day.status().equals("programme") || day.status().equals("holiday")) {
          throw ApiException.conflict("This day now has a programme or is blocked (" + day.reason() + "). Reschedule the appointment instead of confirming it.");
        }
      }
      a.activity.add(Model.entry("Status changed to " + st.replace('_', ' ') + " by " + by));
      a.status = st;
      if (!patch.containsKey("statusMessage")) a.statusMessage = defaultMessage(st, a);
    }
    if (patch.get("adminNote") instanceof String n) a.adminNote = n.length() > 2000 ? n.substring(0, 2000) : n;
    if (patch.get("statusMessage") instanceof String m) a.statusMessage = m.length() > 400 ? m.substring(0, 400) : m;
    return appointments.save(a);
  }

  static String defaultMessage(String status, Appointment a) {
    return switch (status) {
      case "confirmed" -> "Confirmed for " + a.date + " at " + a.slot + ". Please arrive 10 minutes early.";
      case "rejected" -> "Sorry, this request could not be accommodated. Please contact the office or choose another date.";
      case "cancelled" -> "This appointment was cancelled.";
      case "completed" -> "Thank you for meeting with us.";
      default -> a.statusMessage;
    };
  }

  /** Visitor cancels their own booking with reference + mobile. */
  @Transactional
  public Appointment cancelByVisitor(String ref, String mobile) {
    Appointment a = findForVisitor(ref, mobile);
    if (!Appointment.ACTIVE.contains(a.status)) throw ApiException.badRequest("This appointment can no longer be cancelled.");
    if (a.date.isBefore(LocalDate.now(availability.zone()))) throw ApiException.badRequest("This appointment date has passed.");
    a.status = "cancelled";
    a.statusMessage = "You cancelled this appointment.";
    a.activity.add(Model.entry("Cancelled by the visitor"));
    return appointments.save(a);
  }

  public Appointment findForVisitor(String ref, String mobile) {
    return appointments.findByRef(ref == null ? "" : ref.trim().toUpperCase())
        .filter((a) -> a.mobile.equals(normaliseMobile(mobile)))
        .orElseThrow(() -> ApiException.notFound("No appointment matches that reference and mobile number. It"));
  }
}
