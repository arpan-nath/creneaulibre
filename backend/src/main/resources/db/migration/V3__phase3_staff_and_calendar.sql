-- calendar_feed_token stays NULL for existing clinics: the application generates it on the first GET /calendar, since
-- MySQL 8 and H2 have no common function for cryptographically random values.
ALTER TABLE clinics ADD COLUMN (
  calendar_feed_token CHAR(64) NULL UNIQUE
);

CREATE TABLE staff_invitations (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  clinic_id BIGINT NOT NULL,
  email VARCHAR(255) NOT NULL,
  role ENUM('OWNER', 'STAFF') NOT NULL DEFAULT 'STAFF',
  token CHAR(64) NOT NULL UNIQUE,
  status ENUM('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED') NOT NULL DEFAULT 'PENDING',
  expires_at DATETIME NOT NULL,
  accepted_at DATETIME NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_staff_invitations_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE,
  INDEX idx_staff_invitations_clinic_email (clinic_id, email, status)
);
