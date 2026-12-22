CREATE TABLE company_working_hours_settings (
    company_code VARCHAR(50) PRIMARY KEY
        REFERENCES companies(code),
    shift_start TIME NOT NULL DEFAULT '09:30:00',
    arrival_buffer_end TIME NOT NULL DEFAULT '10:15:00',
    daily_required_minutes INTEGER NOT NULL DEFAULT 540,
    flexible_lunch BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_working_hours_daily_minutes
        CHECK (daily_required_minutes BETWEEN 1 AND 1440)
);

INSERT INTO company_working_hours_settings (
    company_code,
    shift_start,
    arrival_buffer_end,
    daily_required_minutes,
    flexible_lunch
)
VALUES
    ('CYOND', '09:30:00', '10:15:00', 540, TRUE),
    ('GORLE', '09:30:00', '10:15:00', 540, TRUE);