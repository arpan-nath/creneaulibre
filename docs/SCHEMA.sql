-- CréneauLibre — MySQL 8 Reference Schema (mirrors Flyway migrations in /backend)

CREATE TABLE clinics (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(150) NOT NULL,
  slug VARCHAR(100) NOT NULL UNIQUE,
  timezone VARCHAR(64) NOT NULL DEFAULT 'America/Toronto',
  contact_email VARCHAR(255) NOT NULL,
  address VARCHAR(255) NULL,
  phone VARCHAR(40) NULL,
  stripe_customer_id VARCHAR(128) NULL UNIQUE,
  stripe_subscription_id VARCHAR(128) NULL UNIQUE,
  subscription_plan ENUM('TRIAL', 'SOLO', 'CLINIC') NOT NULL DEFAULT 'TRIAL',
  subscription_status ENUM('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED') NOT NULL DEFAULT 'TRIALING',
  trial_ends_at DATETIME NULL,
  current_period_end DATETIME NULL,
  last_stripe_event_created_at BIGINT NULL,
  calendar_feed_token CHAR(64) NULL UNIQUE,
  is_demo BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE users (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  clinic_id BIGINT NOT NULL,
  email VARCHAR(255) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  role ENUM('OWNER', 'STAFF') NOT NULL DEFAULT 'OWNER',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_users_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE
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

CREATE TABLE services (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  clinic_id BIGINT NOT NULL,
  name VARCHAR(120) NOT NULL,
  duration_minutes INT NOT NULL DEFAULT 30,
  price_cents INT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_services_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE
);

-- Consent and opt-out per channel (V8). An opt-out is about a contact, not only about its entry:
--   sms_opted_out_at: global. All the clinics share one Twilio number, so a STOP is written on the entries of the phone
--     number in all of them, including entries added later.
--   sms_opt_out_hidden: internal. TRUE when the SMS opt-out is not attributed to the clinic of the entry, which then
--     sees UNAVAILABLE; FALSE, with sms_opted_out_at, means OPTED_OUT. Never returned by the API.
--   email_unsubscribed_at: per clinic. Only written on, and only checked among, the entries of the clinic of the link.
CREATE TABLE waitlist_entries (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  clinic_id BIGINT NOT NULL,
  service_id BIGINT NOT NULL,
  patient_name VARCHAR(150) NOT NULL,
  patient_email VARCHAR(255),
  patient_phone VARCHAR(32),
  notify_channel ENUM('EMAIL', 'SMS', 'BOTH') NOT NULL DEFAULT 'EMAIL',
  status ENUM('WAITING', 'NOTIFIED', 'CLAIMED', 'CANCELLED') NOT NULL DEFAULT 'WAITING',
  consent_given_at DATETIME NULL,
  sms_consent_at DATETIME NULL,
  email_consent_at DATETIME NULL,
  consent_source VARCHAR(32) NULL, -- PATIENT_FORM or CLINIC_ATTESTED
  consent_text_version VARCHAR(32) NULL,
  consent_recorded_by_user_id BIGINT NULL,
  sms_opted_out_at DATETIME NULL, -- the first STOP since the last START
  email_unsubscribed_at DATETIME NULL,
  sms_opt_out_hidden BOOLEAN NOT NULL DEFAULT FALSE,
  -- Order of the last SMS opt-out, in inbound_opt_outs (V9): an earlier START does not cancel it
  sms_last_opt_out_at DATETIME(6) NULL,
  sms_last_opt_out_id BIGINT NULL,
  unsubscribe_token VARCHAR(64) NOT NULL UNIQUE, -- link of the emails, for the clinic of this entry
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_waitlist_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE,
  CONSTRAINT fk_waitlist_service FOREIGN KEY (service_id) REFERENCES services(id) ON DELETE CASCADE,
  CONSTRAINT fk_waitlist_consent_user FOREIGN KEY (consent_recorded_by_user_id) REFERENCES users(id) ON DELETE SET NULL,
  INDEX idx_waitlist_match (clinic_id, service_id, status, created_at),
  -- Opted-out contacts, looked up before each message
  INDEX idx_waitlist_sms_opt_out (sms_opted_out_at, patient_phone),
  INDEX idx_waitlist_email_opt_out (email_unsubscribed_at, patient_email)
);

CREATE TABLE slots (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  clinic_id BIGINT NOT NULL,
  service_id BIGINT NOT NULL,
  practitioner_name VARCHAR(150) NOT NULL,
  starts_at DATETIME NOT NULL,
  ends_at DATETIME NOT NULL,
  status ENUM('BOOKED', 'OPEN', 'CLAIMED', 'EXPIRED') NOT NULL DEFAULT 'BOOKED',
  claimed_by_entry_id BIGINT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_slots_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE,
  CONSTRAINT fk_slots_service FOREIGN KEY (service_id) REFERENCES services(id) ON DELETE CASCADE,
  CONSTRAINT fk_slots_claimed_entry FOREIGN KEY (claimed_by_entry_id) REFERENCES waitlist_entries(id) ON DELETE SET NULL,
  INDEX idx_slots_clinic_status (clinic_id, status, starts_at)
);

CREATE TABLE slot_offers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  slot_id BIGINT NOT NULL,
  waitlist_entry_id BIGINT NOT NULL,
  token CHAR(64) NOT NULL UNIQUE,
  status ENUM('PENDING', 'CLAIMED', 'EXPIRED', 'SUPERSEDED') NOT NULL DEFAULT 'PENDING',
  expires_at DATETIME NOT NULL,
  sent_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  claimed_at DATETIME NULL,
  CONSTRAINT fk_offers_slot FOREIGN KEY (slot_id) REFERENCES slots(id) ON DELETE CASCADE,
  CONSTRAINT fk_offers_entry FOREIGN KEY (waitlist_entry_id) REFERENCES waitlist_entries(id) ON DELETE CASCADE,
  INDEX idx_offers_slot_status (slot_id, status),
  INDEX idx_offers_expiry (status, expires_at)
);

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

-- Number of public demos opened per calendar day in America/Toronto (V7). Holds no personal data and refers to no
-- clinic, so that the counts outlive the demo clinics, which are deleted after 24 hours.
CREATE TABLE demo_session_daily (
  `day` DATE PRIMARY KEY,
  sessions INT NOT NULL DEFAULT 0
);

-- SMS messages handed to a provider, to know which clinic sent the last one before a STOP. The id gives the order,
-- even when two messages have the same time. No phone number of its own: the entry holds it.
CREATE TABLE sms_dispatches (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  waitlist_entry_id BIGINT NOT NULL,
  sent_at DATETIME NOT NULL,
  CONSTRAINT fk_sms_dispatches_entry FOREIGN KEY (waitlist_entry_id) REFERENCES waitlist_entries(id) ON DELETE CASCADE,
  INDEX idx_sms_dispatches_entry (waitlist_entry_id)
);

-- Messages to send (V9), written in the transaction that creates the offer: one row per offer and channel, none for the
-- demos. No contact, name, link or token of a patient: they are read again for each attempt.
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
  -- V10: provider delivery status tracking.
  provider_message_id VARCHAR(64) NULL,
  delivery_status VARCHAR(16) NULL,
  provider_accepted_at DATETIME(6) NULL,
  delivered_at DATETIME(6) NULL,
  delivery_error_code VARCHAR(16) NULL,
  -- Last time the reconciliation asked Twilio about the message.
  delivery_checked_at DATETIME(6) NULL,
  -- Set when the reconciliation gave up, after the end of the offer + 15 minutes, without a final status.
  delivery_unresolved_at DATETIME(6) NULL,
  -- Lease of the instance checking the delivery status.
  delivery_claimed_until DATETIME(6) NULL,
  -- DATETIME(6) since V10: the latency is measured from the creation, to the microsecond.
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  -- No foreign key on offer_id: see V9 and docs/decisions.md (MySQL 9.7.4 cascade bug).
  CONSTRAINT fk_outbox_clinic FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE CASCADE,
  CONSTRAINT uk_outbox_offer_channel UNIQUE (offer_id, channel),
  CONSTRAINT uk_outbox_provider_message_id UNIQUE (provider_message_id),
  INDEX idx_outbox_due (status, next_attempt_at, claimed_until),
  INDEX idx_outbox_sms_latency (channel, delivery_status, delivered_at),
  INDEX idx_outbox_delivery_reconcile (channel, status, delivery_status),
  INDEX idx_outbox_sms_created (channel, created_at)
);

-- Rows to lock (V9): a message and an opt-out of the same contact go one after the other, and a claim waits for neither.
-- V9 creates all of them, from 0 to 4095, and nothing adds or deletes any. The stripe of a contact is computed in memory
-- and never stored: the table holds nothing about the patients. Never add a column.
CREATE TABLE contact_send_locks (
  stripe INT NOT NULL PRIMARY KEY
);

-- Opt-outs and opt-ins received and not applied yet (V9): the request only adds a row, which blocks the messages at once;
-- a scheduled task applies it to the entries, then deletes it. Personal data: contact_key is never logged, and no row
-- outlives its processing. No foreign key, on purpose: see V9.
CREATE TABLE inbound_opt_outs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  -- STOP, START, CARRIER_21610 or UNSUBSCRIBE.
  type VARCHAR(16) NOT NULL,
  -- E.164 phone or normalized email. NULL: UNSUBSCRIBE of an entry without a valid email, which entry_id gives.
  contact_key VARCHAR(255) NULL,
  -- Only for UNSUBSCRIBE: an SMS opt-out is about all the clinics.
  clinic_id BIGINT NULL,
  -- The entry of the unsubscribe link, or the one whose SMS got the error 21610.
  entry_id BIGINT NULL,
  -- The requests of a contact are applied in the order (received_at, id).
  received_at DATETIME(6) NOT NULL,
  -- Set with the change of the entries, right before the row is deleted.
  processed_at DATETIME(6) NULL,
  -- While it is in the future, one instance is applying the row.
  claimed_until DATETIME(6) NULL,
  INDEX idx_inbound_contact (contact_key, received_at, id),
  INDEX idx_inbound_due (processed_at, received_at, id)
);

-- Keyed hashes (HMAC-SHA256 with CONTACT_HASH_KEY) of opted-out contacts (V11): survives the erasure of removed
-- waitlist entries and opt-outs received for contacts with no active entry. No foreign key, on purpose: see V9/V10.
-- scope_clinic_id enforces uniqueness for global SMS rows (clinic_id IS NULL -> 0) on MySQL 8, MySQL 9.7.4 and H2.
CREATE TABLE contact_suppressions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  -- NULL for SMS (all clinics); clinic id for EMAIL (that clinic only).
  clinic_id BIGINT NULL,
  scope_clinic_id BIGINT GENERATED ALWAYS AS (COALESCE(clinic_id, 0)) STORED NOT NULL,
  -- SMS or EMAIL.
  channel VARCHAR(16) NOT NULL,
  -- 64-char lowercase hex HMAC-SHA256 of the normalized contact (E.164 phone or lowercased trimmed email). Never logged.
  contact_hash CHAR(64) NOT NULL,
  -- TWILIO_WEBHOOK, TWILIO_21610, PUBLIC_UNSUBSCRIBE or MIGRATION_BACKFILL.
  source VARCHAR(32) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_contact_suppressions_scope UNIQUE (channel, scope_clinic_id, contact_hash)
);
