ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS site_title VARCHAR(200);

ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS site_location VARCHAR(500);

ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS site_latitude DOUBLE PRECISION;

ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS site_longitude DOUBLE PRECISION;

ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS site_approval_status VARCHAR(20);
