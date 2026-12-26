-- Price of a service in cents, used to estimate the revenue saved by the filled slots; NULL when it is not known.
ALTER TABLE services ADD COLUMN price_cents INT NULL;

-- Clinic of the public demo: never sends any external notification, and has no access to Stripe.
ALTER TABLE clinics ADD COLUMN is_demo BOOLEAN NOT NULL DEFAULT FALSE;
