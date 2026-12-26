-- Append-only history of the changes made in a clinic. actor_email and actor_role are copies, which outlive the user;
-- the three actor columns are NULL when nobody is signed in.
CREATE TABLE audit_logs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  clinic_id BIGINT NOT NULL,
  actor_user_id BIGINT NULL,
  actor_email VARCHAR(255) NULL,
  actor_role VARCHAR(32) NULL,
  action VARCHAR(64) NOT NULL,
  entity_type VARCHAR(64) NOT NULL,
  entity_id BIGINT NULL,
  metadata_json TEXT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_audit_logs_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE,
  CONSTRAINT fk_audit_logs_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON DELETE SET NULL,
  INDEX idx_audit_logs_clinic_created (clinic_id, created_at DESC, id DESC),
  INDEX idx_audit_logs_clinic_action (clinic_id, action, created_at DESC, id DESC),
  INDEX idx_audit_logs_clinic_entity (clinic_id, entity_type, entity_id)
);
