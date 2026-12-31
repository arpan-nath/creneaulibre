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
