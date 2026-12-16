ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS site_approver_note VARCHAR(500);
