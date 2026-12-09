CREATE TABLE events (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  slug VARCHAR(90) NOT NULL,
  title VARCHAR(140) NOT NULL,
  category VARCHAR(60) NOT NULL,
  status VARCHAR(20) NOT NULL,
  date DATE NOT NULL,
  start_time VARCHAR(5) NOT NULL,
  end_time VARCHAR(5) NULL,
  venue VARCHAR(140) NOT NULL,
  city VARCHAR(80) NOT NULL,
  map_url VARCHAR(600) NULL,
  poster_url VARCHAR(600) NULL,
  tone VARCHAR(40) NULL,
  description TEXT NULL,
  agenda JSON NULL,
  summary TEXT NULL,
  media_count INT NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_events_slug UNIQUE (slug),
  INDEX ix_events_date_status (date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE updates (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  slug VARCHAR(90) NOT NULL,
  title VARCHAR(160) NOT NULL,
  category VARCHAR(60) NOT NULL,
  status VARCHAR(20) NOT NULL,
  important BIT NOT NULL DEFAULT 0,
  publish_at DATETIME(6) NULL,
  image_url VARCHAR(600) NULL,
  tone VARCHAR(40) NULL,
  summary VARCHAR(400) NULL,
  body MEDIUMTEXT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_updates_slug UNIQUE (slug),
  INDEX ix_updates_status_publish (status, publish_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE journey_items (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  sort_order INT NOT NULL DEFAULT 0,
  year VARCHAR(20) NOT NULL,
  category VARCHAR(60) NOT NULL,
  title VARCHAR(140) NOT NULL,
  description TEXT NULL,
  image_url VARCHAR(600) NULL,
  tone VARCHAR(40) NULL,
  related_label VARCHAR(80) NULL,
  related_url VARCHAR(600) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE services (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  title VARCHAR(140) NOT NULL,
  category VARCHAR(60) NOT NULL,
  date VARCHAR(10) NULL,
  description TEXT NULL,
  image_url VARCHAR(600) NULL,
  tone VARCHAR(40) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE albums (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  name VARCHAR(80) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE gallery_items (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  type VARCHAR(10) NOT NULL,
  title VARCHAR(140) NOT NULL,
  category VARCHAR(60) NOT NULL,
  date VARCHAR(10) NULL,
  url VARCHAR(600) NULL,
  tone VARCHAR(40) NULL,
  featured BIT NOT NULL DEFAULT 0,
  album_id VARCHAR(40) NULL,
  alt VARCHAR(220) NULL,
  video_url VARCHAR(600) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE site_documents (
  name VARCHAR(20) NOT NULL PRIMARY KEY,
  data JSON NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
