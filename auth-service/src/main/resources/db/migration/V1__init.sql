CREATE TABLE admin_users (
  id                VARCHAR(40)  NOT NULL PRIMARY KEY,
  name              VARCHAR(80)  NOT NULL,
  email             VARCHAR(160) NOT NULL,
  role              VARCHAR(20)  NOT NULL,
  status            VARCHAR(20)  NOT NULL,
  password_hash     VARCHAR(100) NULL,
  totp_secret       VARCHAR(64)  NULL,
  totp_confirmed    BIT          NOT NULL DEFAULT 0,
  last_totp_step    BIGINT       NOT NULL DEFAULT 0,
  failed_attempts   INT          NOT NULL DEFAULT 0,
  locked_until      DATETIME(6)  NULL,
  last_active       DATETIME(6)  NULL,
  created_at        DATETIME(6)  NOT NULL,
  updated_at        DATETIME(6)  NOT NULL,
  CONSTRAINT uk_admin_users_email UNIQUE (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE password_tokens (
  id          VARCHAR(40)  NOT NULL PRIMARY KEY,
  user_id     VARCHAR(40)  NOT NULL,
  token_hash  CHAR(64)     NOT NULL,
  purpose     VARCHAR(10)  NOT NULL,
  expires_at  DATETIME(6)  NOT NULL,
  used_at     DATETIME(6)  NULL,
  created_at  DATETIME(6)  NOT NULL,
  updated_at  DATETIME(6)  NOT NULL,
  CONSTRAINT uk_password_tokens_hash UNIQUE (token_hash),
  CONSTRAINT fk_password_tokens_user FOREIGN KEY (user_id) REFERENCES admin_users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
