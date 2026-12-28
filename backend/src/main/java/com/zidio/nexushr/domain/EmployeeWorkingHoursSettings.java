package com.zidio.nexushr.domain;

import jakarta.persistence.*;
import java.time.LocalTime;

@Entity
@Table(name = "employee_working_hours_settings")
public class EmployeeWorkingHoursSettings {

    @Id
    @Column(name = "employee_id")
    private Long employeeId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "shift_start", nullable = false)
    private LocalTime shiftStart;

    @Column(name = "arrival_buffer_end", nullable = false)
    private LocalTime arrivalBufferEnd;

    @Column(name = "daily_required_minutes", nullable = false)
    private int dailyRequiredMinutes;

    @Column(name = "flexible_lunch", nullable = false)
    private boolean flexibleLunch = true;

    public Long getEmployeeId() {
        return employeeId;
    }

    public void setEmployee(Employee employee) {
        this.employee = employee;
    }

    public Employee getEmployee() {
        return employee;
    }

    public LocalTime getShiftStart() {
        return shiftStart;
    }

    public void setShiftStart(LocalTime shiftStart) {
        this.shiftStart = shiftStart;
    }

    public LocalTime getArrivalBufferEnd() {
        return arrivalBufferEnd;
    }

    public void setArrivalBufferEnd(LocalTime arrivalBufferEnd) {
        this.arrivalBufferEnd = arrivalBufferEnd;
    }

    public int getDailyRequiredMinutes() {
        return dailyRequiredMinutes;
    }

    public void setDailyRequiredMinutes(int dailyRequiredMinutes) {
        this.dailyRequiredMinutes = dailyRequiredMinutes;
    }

    public boolean isFlexibleLunch() {
        return flexibleLunch;
    }

    public void setFlexibleLunch(boolean flexibleLunch) {
        this.flexibleLunch = flexibleLunch;
    }
}