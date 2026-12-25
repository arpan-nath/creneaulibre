-- One ALTER TABLE per table, with a parenthesized column list: understood by both MySQL 8 and H2 (MODE=MySQL),
-- and atomic on MySQL, where DDL statements cannot be rolled back together.
-- last_stripe_event_created_at: date of the last Stripe event applied, in epoch seconds as sent by Stripe.
ALTER TABLE clinics ADD COLUMN (
  stripe_customer_id VARCHAR(128) NULL UNIQUE,
  stripe_subscription_id VARCHAR(128) NULL UNIQUE,
  subscription_plan ENUM('TRIAL', 'SOLO', 'CLINIC') NOT NULL DEFAULT 'TRIAL',
  subscription_status ENUM('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED') NOT NULL DEFAULT 'TRIALING',
  trial_ends_at DATETIME NULL,
  current_period_end DATETIME NULL,
  last_stripe_event_created_at BIGINT NULL
);

ALTER TABLE waitlist_entries ADD COLUMN (
  consent_given_at DATETIME NULL
);

-- Clinics registered before billing existed get the same 14-day trial as new ones, starting now. Without an end
-- date, their trial would be considered over and they could no longer cancel slots (402 SUBSCRIPTION_REQUIRED).
UPDATE clinics SET trial_ends_at = TIMESTAMPADD(DAY, 14, CURRENT_TIMESTAMP);
