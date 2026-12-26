-- Price of a service in cents, used to estimate the revenue saved by the filled slots; NULL when it is not known.
ALTER TABLE services ADD COLUMN price_cents INT NULL;
