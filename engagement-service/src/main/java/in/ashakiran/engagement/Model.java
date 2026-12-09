package in.ashakiran.engagement;

import com.fasterxml.jackson.annotation.JsonIgnore;
import in.ashakiran.common.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public final class Model {
  private Model() {}

  public static Map<String, Object> entry(String text) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("at", Instant.now().toString());
    m.put("text", text);
    return m;
  }

  @Entity
  @Table(name = "enquiries")
  public static class Enquiry extends BaseEntity {
    public String ref;
    public String name;
    public String mobile;
    public String email = "";
    public String district = "";
    public String purpose;
    public String subject;
    public String message;
    public String status = "new";
    public String assignedTo = "";
    public String priority = "normal";
    public String attachmentName = "";
    @JsonIgnore public String attachmentPath;
    public String source = "website";
    @JdbcTypeCode(SqlTypes.JSON) public List<Map<String, Object>> notes = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON) public List<Map<String, Object>> activity = new ArrayList<>();

    public interface Repo extends JpaRepository<Enquiry, String> {
      boolean existsByRef(String ref);
    }
  }

  @Entity
  @Table(name = "appointments")
  public static class Appointment extends BaseEntity {
    public String ref;
    public String name;
    public String mobile;
    public String email = "";
    public String district = "";
    public String purpose;
    public String notes = "";
    public LocalDate date;
    public String slot;
    /** requested | confirmed | rejected | cancelled | completed | no_show */
    public String status = "requested";
    public String adminNote = "";
    /** Shown to the visitor when they check their booking. */
    public String statusMessage = "";
    @JdbcTypeCode(SqlTypes.JSON) public List<Map<String, Object>> activity = new ArrayList<>();

    public static final List<String> ACTIVE = List.of("requested", "confirmed");

    public interface Repo extends JpaRepository<Appointment, String> {
      Optional<Appointment> findByRef(String ref);
      boolean existsByRef(String ref);
      List<Appointment> findByDateBetweenOrderByDateAscSlotAsc(LocalDate from, LocalDate to);
      List<Appointment> findByDateBetweenAndStatusIn(LocalDate from, LocalDate to, Collection<String> statuses);
      List<Appointment> findByMobileAndDateAndStatusIn(String mobile, LocalDate date, Collection<String> statuses);
      long countByStatus(String status);
    }
  }

  @Entity
  @Table(name = "blocked_dates")
  public static class BlockedDate extends BaseEntity {
    public LocalDate date;
    public String reason;

    public interface Repo extends JpaRepository<BlockedDate, String> {
      List<BlockedDate> findByDateBetweenOrderByDateAsc(LocalDate from, LocalDate to);
      boolean existsByDate(LocalDate date);
    }
  }

  @Entity(name = "AppointmentSettingsRow")
  @Table(name = "appointment_settings")
  public static class SettingsRow {
    @Id public Integer id = 1;
    @JdbcTypeCode(SqlTypes.JSON) public AppointmentSettings data = new AppointmentSettings();
    public Instant updatedAt;

    @PrePersist @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public interface Repo extends JpaRepository<SettingsRow, Integer> {
      /** SELECT … FOR UPDATE: bookings run one at a time, so slot capacity cannot be exceeded. */
      @Lock(LockModeType.PESSIMISTIC_WRITE)
      @Query("select s from AppointmentSettingsRow s where s.id = 1")
      Optional<SettingsRow> lockRow();
    }
  }

  /** Booking rules, editable by a Super Admin. Programme days are ALWAYS blocked (not configurable). */
  public static class AppointmentSettings {
    public boolean enabled = true;
    /** ISO weekdays: 1 = Monday … 7 = Sunday. */
    public List<Integer> workingDays = new ArrayList<>(List.of(1, 2, 3, 4, 5, 6));
    public List<String> slots = new ArrayList<>(List.of("10:00", "10:30", "11:00", "11:30", "12:00", "12:30", "15:00", "15:30", "16:00", "16:30"));
    public int slotMinutes = 30;
    public int capacityPerSlot = 2;
    public int bookingWindowDays = 60;
    public int minNoticeHours = 12;
    public String location = "Office";
    public String instructions = "Please arrive 10 minutes early and bring any documents related to your request.";
    public List<String> purposes = new ArrayList<>(List.of("Personal meeting", "Public grievance", "Event invitation", "Community / organisation", "Media", "Other"));
  }
}
