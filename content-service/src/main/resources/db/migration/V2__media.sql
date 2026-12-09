-- Metadata for every uploaded image. The file itself lives on disk under app.upload-dir;
-- `path` is relative to that directory (never an absolute or user-supplied path).
CREATE TABLE media (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  file_name VARCHAR(40) NOT NULL,
  path VARCHAR(80) NOT NULL,
  original_name VARCHAR(200) NULL,
  content_type VARCHAR(40) NOT NULL,
  size_bytes BIGINT NOT NULL,
  width INT NULL,
  height INT NULL,
  uploaded_by VARCHAR(80) NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'active', -- active | trashed | purged
  trashed_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_media_file UNIQUE (file_name),
  INDEX ix_media_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
