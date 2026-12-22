package com.zidio.nexushr.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalTime;

@Entity
@Table(name = "company_working_hours_settings")
public class CompanyWorkingHoursSettings {

    @Id
    @Column(name = "company_code", nullable = false, length = 50)
    private String companyCode;

    @Column(name = "shift_start", nullable = false)
    private LocalTime shiftStart = LocalTime.of(9, 30);

    @Column(name = "arrival_buffer_end", nullable = false)
    private LocalTime arrivalBufferEnd = LocalTime.of(10, 15);

    @Column(name = "daily_required_minutes", nullable = false)
    private int dailyRequiredMinutes = 540;

    @Column(name = "flexible_lunch", nullable = false)
    private boolean flexibleLunch = true;

    public String getCompanyCode() {
        return companyCode;
    }

    public void setCompanyCode(String companyCode) {
        this.companyCode = companyCode;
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