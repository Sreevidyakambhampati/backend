-- Runs once, when the MySQL data volume is first created.
CREATE DATABASE IF NOT EXISTS ak_auth CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS ak_content CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS ak_engagement CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS ak_social CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
-- MYSQL_USER is created by the image; give it access to the four service databases only.
GRANT ALL PRIVILEGES ON ak_auth.* TO 'ashakiran'@'%';
GRANT ALL PRIVILEGES ON ak_content.* TO 'ashakiran'@'%';
GRANT ALL PRIVILEGES ON ak_engagement.* TO 'ashakiran'@'%';
GRANT ALL PRIVILEGES ON ak_social.* TO 'ashakiran'@'%';
FLUSH PRIVILEGES;
