CREATE TABLE social_accounts (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  platform VARCHAR(30) NOT NULL,
  account_name VARCHAR(120) NULL,
  handle VARCHAR(120) NULL,
  url VARCHAR(600) NULL,
  status VARCHAR(20) NOT NULL,
  connected_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO social_accounts (id, platform, status, created_at, updated_at) VALUES
  ('instagram', 'instagram', 'not_connected', NOW(6), NOW(6)),
  ('facebook', 'facebook', 'not_connected', NOW(6), NOW(6)),
  ('x', 'x', 'not_connected', NOW(6), NOW(6)),
  ('linkedin', 'linkedin', 'not_connected', NOW(6), NOW(6)),
  ('youtube', 'youtube', 'not_connected', NOW(6), NOW(6)),
  ('whatsappChannel', 'whatsappChannel', 'not_connected', NOW(6), NOW(6));

CREATE TABLE social_posts (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  caption TEXT NULL,
  hashtags VARCHAR(1000) NULL,
  location VARCHAR(120) NULL,
  link VARCHAR(600) NULL,
  media_url VARCHAR(600) NULL,
  media_tone VARCHAR(40) NULL,
  ratio VARCHAR(10) NULL,
  platforms JSON NOT NULL,
  custom JSON NULL,
  results JSON NULL,
  status VARCHAR(20) NOT NULL,
  created_by VARCHAR(80) NULL,
  scheduled_at DATETIME(6) NULL,
  sent_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  INDEX ix_social_posts_schedule (status, scheduled_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
