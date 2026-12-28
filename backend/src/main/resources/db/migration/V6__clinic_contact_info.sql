-- How patients reach the clinic, shown with their offers. NULL when the clinic has not provided it.
ALTER TABLE clinics ADD COLUMN (
  address VARCHAR(255) NULL,
  phone VARCHAR(40) NULL
);
