CREATE TABLE employee_working_hours_settings (
    employee_id BIGINT PRIMARY KEY
        REFERENCES employees(id) ON DELETE CASCADE,
    shift_start TIME NOT NULL,
    arrival_buffer_end TIME NOT NULL,
    daily_required_minutes INTEGER NOT NULL,
    flexible_lunch BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_employee_working_hours_daily_minutes
        CHECK (daily_required_minutes BETWEEN 1 AND 1440),
    CONSTRAINT chk_employee_working_hours_arrival
        CHECK (arrival_buffer_end > shift_start)
);

CREATE INDEX idx_employee_working_hours_employee
    ON employee_working_hours_settings(employee_id);