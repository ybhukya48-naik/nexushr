ALTER TABLE leave_requests
    ADD COLUMN site_title VARCHAR(200),
    ADD COLUMN site_latitude DOUBLE PRECISION,
    ADD COLUMN site_longitude DOUBLE PRECISION,
    ADD COLUMN site_accuracy_meters DOUBLE PRECISION;
