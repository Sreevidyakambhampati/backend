CREATE TABLE enquiries (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  ref VARCHAR(20) NOT NULL,
  name VARCHAR(80) NOT NULL,
  mobile VARCHAR(20) NOT NULL,
  email VARCHAR(160) NULL,
  district VARCHAR(60) NULL,
  purpose VARCHAR(60) NOT NULL,
  subject VARCHAR(160) NOT NULL,
  message TEXT NOT NULL,
  status VARCHAR(20) NOT NULL,
  assigned_to VARCHAR(40) NULL,
  priority VARCHAR(10) NOT NULL DEFAULT 'normal',
  attachment_name VARCHAR(200) NULL,
  attachment_path VARCHAR(200) NULL,
  source VARCHAR(20) NOT NULL DEFAULT 'website',
  notes JSON NULL,
  activity JSON NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_enquiries_ref UNIQUE (ref),
  INDEX ix_enquiries_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Single row (id = 1). Also used as the lock that serialises bookings so slot capacity can never be exceeded.
CREATE TABLE appointment_settings (
  id INT NOT NULL PRIMARY KEY,
  data JSON NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE blocked_dates (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  date DATE NOT NULL,
  reason VARCHAR(140) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_blocked_dates_date UNIQUE (date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE appointments (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  ref VARCHAR(20) NOT NULL,
  name VARCHAR(80) NOT NULL,
  mobile VARCHAR(20) NOT NULL,
  email VARCHAR(160) NULL,
  district VARCHAR(60) NULL,
  purpose VARCHAR(60) NOT NULL,
  notes TEXT NULL,
  date DATE NOT NULL,
  slot VARCHAR(5) NOT NULL,
  status VARCHAR(20) NOT NULL,
  admin_note TEXT NULL,
  status_message VARCHAR(400) NULL,
  activity JSON NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_appointments_ref UNIQUE (ref),
  INDEX ix_appointments_date_slot (date, slot, status),
  INDEX ix_appointments_mobile_date (mobile, date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
