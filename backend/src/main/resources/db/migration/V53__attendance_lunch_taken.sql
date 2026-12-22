ALTER TABLE attendance_records
    ADD COLUMN lunch_taken BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE attendance_records
SET lunch_taken = TRUE
WHERE break_minutes > 0;
