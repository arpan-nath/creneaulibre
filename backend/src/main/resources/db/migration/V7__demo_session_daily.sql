-- Number of public demos opened per calendar day in America/Toronto. Holds no personal data and refers to no clinic, so
-- that the counts outlive the demo clinics, which are deleted after 24 hours.
-- `day` is quoted because it is a reserved word in H2, though not in MySQL.
CREATE TABLE demo_session_daily (
  `day` DATE PRIMARY KEY,
  sessions INT NOT NULL DEFAULT 0
);
