-- Messages to send, written in the transaction that creates the offer, so that none is lost when the application stops.
-- One row per offer and channel. Deliberately without any contact, name, link or token: they are read again from the
-- offer and the waitlist entry for each attempt, as the consent is.
-- Only adds tables: the earlier offers get no row, and the previous version of the application ignores them.
-- No foreign key from offer_id to slot_offers: on MySQL 9.7.4, with the default SQL-layer foreign keys, a cascading
-- child of slot_offers makes DELETE FROM clinics leave slot_offers behind (MySQL bug #121880). The clinic foreign key
-- still removes the messages when the clinic is deleted. DemoClinicCleanupService deletes the offers before the clinic.
CREATE TABLE notification_outbox (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  offer_id BIGINT NOT NULL,
  clinic_id BIGINT NOT NULL,
  -- SMS or EMAIL.
  channel VARCHAR(16) NOT NULL,
  -- PENDING, SENT, FAILED or CANCELLED.
  status VARCHAR(16) NOT NULL,
  attempt_count INT NOT NULL DEFAULT 0,
  next_attempt_at DATETIME NOT NULL,
  -- While it is in the future, one thread of one instance is sending the message.
  claimed_until DATETIME NULL,
  -- A code of the application, never a value received from a provider as is.
  last_error_code VARCHAR(64) NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_outbox_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE,
  CONSTRAINT uk_outbox_offer_channel UNIQUE (offer_id, channel),
  INDEX idx_outbox_due (status, next_attempt_at, claimed_until)
);

-- One row to lock for each contact, so that a message and an opt-out of the same contact go one after the other, without
-- locking the waitlist entries, which the claims need. Created at the first message or opt-out, then kept.
-- SHA-256, in lower case hexadecimal, of "SMS:" + the E.164 phone number, or of "EMAIL:" + the id of the clinic + ":" +
-- the normalized email. Never the contact itself. No foreign key: a contact belongs to no entry, and see above.
CREATE TABLE contact_send_locks (
  contact_hash CHAR(64) NOT NULL PRIMARY KEY
);
