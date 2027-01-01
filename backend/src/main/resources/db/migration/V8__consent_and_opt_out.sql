-- Consent and opt-out per channel (CASL, Law 25). consent_given_at is kept for compatibility.
-- One parenthesized ALTER TABLE, as in V2: understood by both MySQL 8 and H2 (MODE=MySQL), and atomic on MySQL.
-- The indexes hold the opted-out contacts, which are looked up before each message.
ALTER TABLE waitlist_entries ADD COLUMN (
  sms_consent_at DATETIME NULL,
  email_consent_at DATETIME NULL,
  consent_source VARCHAR(32) NULL,
  consent_text_version VARCHAR(32) NULL,
  consent_recorded_by_user_id BIGINT NULL,
  sms_opted_out_at DATETIME NULL,
  email_unsubscribed_at DATETIME NULL,
  -- True when the SMS opt-out is not attributed to the clinic of this entry: that clinic sees UNAVAILABLE.
  sms_opt_out_hidden BOOLEAN NOT NULL DEFAULT FALSE,
  unsubscribe_token VARCHAR(64) NULL UNIQUE,
  CONSTRAINT fk_waitlist_consent_user FOREIGN KEY (consent_recorded_by_user_id) REFERENCES users(id) ON DELETE SET NULL,
  INDEX idx_waitlist_sms_opt_out (sms_opted_out_at, patient_phone),
  INDEX idx_waitlist_email_opt_out (email_unsubscribed_at, patient_email)
);

-- Entries of the public form, the only ones with a consent_given_at so far: the patients consented for the channels
-- they chose, to the wording that preceded the versioned texts.
UPDATE waitlist_entries SET
  consent_source = 'PATIENT_FORM',
  consent_text_version = 'v1-legacy',
  sms_consent_at = CASE WHEN notify_channel IN ('SMS', 'BOTH') AND TRIM(patient_phone) <> ''
    THEN consent_given_at END,
  email_consent_at = CASE WHEN notify_channel IN ('EMAIL', 'BOTH') AND TRIM(patient_email) <> ''
    THEN consent_given_at END
WHERE consent_given_at IS NOT NULL;

-- Entries added by a clinic have no proof of consent: they stay without any, and are no longer notified until the
-- clinic attests it.

-- The token must be unguessable. UUID() is random on H2, but derived from the time on MySQL, and REPLACE(UUID(), ...)
-- can even give the same value to all the rows there. MySQL runs the content of the version comment below, and
-- therefore uses 32 random bytes; H2 ignores it.
UPDATE waitlist_entries SET unsubscribe_token = COALESCE(/*!80000 LOWER(HEX(RANDOM_BYTES(32))), */ UUID());

ALTER TABLE waitlist_entries MODIFY COLUMN unsubscribe_token VARCHAR(64) NOT NULL;

-- SMS messages handed to a provider, to know which clinic sent the last one before a STOP. The id gives the order,
-- even when two messages have the same time. No phone number of its own: the entry holds it.
CREATE TABLE sms_dispatches (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  waitlist_entry_id BIGINT NOT NULL,
  sent_at DATETIME NOT NULL,
  CONSTRAINT fk_sms_dispatches_entry FOREIGN KEY (waitlist_entry_id) REFERENCES waitlist_entries(id) ON DELETE CASCADE,
  INDEX idx_sms_dispatches_entry (waitlist_entry_id)
);

-- Earlier offers of real clinics to patients who chose SMS are the best available record of earlier SMS messages.
INSERT INTO sms_dispatches (waitlist_entry_id, sent_at)
SELECT o.waitlist_entry_id, o.sent_at
FROM slot_offers o
JOIN waitlist_entries e ON e.id = o.waitlist_entry_id
JOIN clinics c ON c.id = e.clinic_id
WHERE c.is_demo = FALSE AND e.notify_channel IN ('SMS', 'BOTH')
  AND e.patient_phone IS NOT NULL AND TRIM(e.patient_phone) <> ''
ORDER BY o.id;
