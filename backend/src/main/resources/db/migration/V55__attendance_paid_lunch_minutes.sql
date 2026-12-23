ALTER TABLE attendance_records
    ADD COLUMN lunch_minutes INTEGER NOT NULL DEFAULT 0;

ALTER TABLE attendance_records
    ADD CONSTRAINT chk_attendance_lunch_minutes
    CHECK (lunch_minutes BETWEEN 0 AND 60);
