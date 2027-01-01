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

-- Rows to lock, so that a message and an opt-out of the same contact go one after the other, without locking the waitlist
-- entries, which the claims need. The application computes the stripe of a contact in memory, and never stores it: the
-- table holds nothing about the patients. Never add a column nor a row: see ContactSendLocks and docs/decisions.md.
CREATE TABLE contact_send_locks (
  stripe INT NOT NULL PRIMARY KEY
);

-- All the stripes, from 0 to 4095: 16 x 16 x 16. Not a recursive query, which MySQL stops after 1000 rows by default
-- (cte_max_recursion_depth).
INSERT INTO contact_send_locks (stripe)
SELECT a.n + 16 * b.n + 256 * c.n
FROM (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5
    UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9 UNION ALL SELECT 10 UNION ALL SELECT 11
    UNION ALL SELECT 12 UNION ALL SELECT 13 UNION ALL SELECT 14 UNION ALL SELECT 15) a
CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5
    UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9 UNION ALL SELECT 10 UNION ALL SELECT 11
    UNION ALL SELECT 12 UNION ALL SELECT 13 UNION ALL SELECT 14 UNION ALL SELECT 15) b
CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5
    UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9 UNION ALL SELECT 10 UNION ALL SELECT 11
    UNION ALL SELECT 12 UNION ALL SELECT 13 UNION ALL SELECT 14 UNION ALL SELECT 15) c;
