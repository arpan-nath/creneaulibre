-- Twilio delivery status tracking on notification_outbox (Loop 3).
-- Adds provider message id (SID), monotonic delivery status, accept/delivery timestamps (microsecond precision UTC),
-- and provider error code. No new foreign keys (avoids MySQL 9.7.4 bug #121880).
-- Runs on H2, MySQL 8 and MySQL 9.7.4. Applying in production requires Arpan's green light.
ALTER TABLE notification_outbox ADD COLUMN (
  -- Provider message identifier (e.g. Twilio MessageSid SM...). Multiple NULLs allowed by UNIQUE.
  provider_message_id VARCHAR(64) NULL,
  -- ACCEPTED, SENT, DELIVERED, UNDELIVERED or FAILED.
  delivery_status VARCHAR(16) NULL,
  provider_accepted_at DATETIME(6) NULL,
  delivered_at DATETIME(6) NULL,
  -- Sanitized provider error code (e.g. Twilio ErrorCode 30003); never a message body or phone number.
  delivery_error_code VARCHAR(16) NULL
);

ALTER TABLE notification_outbox
  ADD CONSTRAINT uk_outbox_provider_message_id UNIQUE (provider_message_id);

CREATE INDEX idx_outbox_sms_latency
  ON notification_outbox (channel, delivery_status, delivered_at);
