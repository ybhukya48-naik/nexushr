package com.zidio.nexushr.domain;

import jakarta.persistence.*;

import com.zidio.nexushr.service.AttendanceRules;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Entity
@Table(
    name = "attendance_records",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_attendance_employee_date",
            columnNames = {"employee_id", "attendance_date"}
        )
    },
    indexes = {
        @Index(
            name = "idx_attendance_date",
            columnList = "attendance_date"
        ),
        @Index(
            name = "idx_attendance_employee_date",
            columnList = "employee_id, attendance_date"
        )
    }
)
public class AttendanceRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "attendance_date", nullable = false)
    private LocalDate attendanceDate;

    @Column(name = "check_in_time")
    private LocalDateTime checkInTime;

    @Column(name = "check_out_time")
    private LocalDateTime checkOutTime;

    @Column(name = "checkout_reason", length = 40)
    private String checkoutReason;

    @Column(name = "work_minutes", nullable = false)
    private Integer workMinutes = 0;

    @Column(name = "late_arrival_minutes", nullable = false)
    private Integer lateArrivalMinutes = 0;

    @Column(name = "overtime_minutes", nullable = false)
    private Integer overtimeMinutes = 0;

    @Column(name = "session_started_at")
    private LocalDateTime sessionStartedAt;

    @Column(name = "closed_work_minutes", nullable = false)
    private Integer closedWorkMinutes = 0;

    @Column(name = "break_minutes", nullable = false)
    private Integer breakMinutes = 0;

    @Column(name = "lunch_minutes", nullable = false)
    private Integer lunchMinutes = 0;

    @Column(name = "manual_lunch", nullable = false)
    private boolean manualLunch;

    @Column(name = "lunch_started_at")
    private LocalDateTime lunchStartedAt;

    @Column(name = "lunch_taken", nullable = false)
    private boolean lunchTaken = false;

    @Column(name = "attendance_status", length = 20)
    private String attendanceStatus;

    @Column(name = "last_activity_at")
    private LocalDateTime lastActivityAt;

    @Column(name = "session_idle_minutes", nullable = false)
    private Integer sessionIdleMinutes = 0;

    @Column(name = "late_warning", nullable = false)
    private Boolean lateWarning = false;

    @Column(name = "yellow_flag", nullable = false)
    private Boolean yellowFlag = false;

    @Column(name = "red_flag", nullable = false)
    private Boolean redFlag = false;

    @Column(name = "blue_flag", nullable = false)
    private Boolean blueFlag = false;

    @Column(name = "deducted_minutes", nullable = false)
    private Integer deductedMinutes = 0;

    @Column(name = "penalty_note", length = 500)
    private String penaltyNote;

    @Column(name = "selfie_captured", nullable = false)
    private Boolean selfieCaptured = false;

    @Column(name = "site_title", length = 200)
    private String siteTitle;

    @Column(name = "site_location", length = 500)
    private String siteLocation;

    @Column(name = "site_latitude")
    private Double siteLatitude;

    @Column(name = "site_longitude")
    private Double siteLongitude;

    @Column(name = "site_approval_status", length = 20)
    private String siteApprovalStatus;

    @Column(name = "site_approver_note", length = 500)
    private String siteApproverNote;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public void setEmployee(Employee employee) {
        this.employee = employee;
    }

    public LocalDate getAttendanceDate() {
        return attendanceDate;
    }

    public void setAttendanceDate(LocalDate attendanceDate) {
        this.attendanceDate = attendanceDate;
    }

    public LocalDateTime getCheckInTime() {
        return checkInTime;
    }

    public void setCheckInTime(LocalDateTime checkInTime) {
        this.checkInTime = checkInTime;
    }

    public LocalDateTime getCheckOutTime() {
        return checkOutTime;
    }

    public void setCheckOutTime(LocalDateTime checkOutTime) {
        this.checkOutTime = checkOutTime;
    }

    public String getCheckoutReason() {
        return checkoutReason;
    }

    public void setCheckoutReason(String checkoutReason) {
        this.checkoutReason = checkoutReason;
    }

    public Integer getWorkMinutes() {
        if (checkInTime != null && checkOutTime == null) {
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Kolkata"));
            if (manualLunch) {
                int closed = closedWorkMinutes == null ? 0 : closedWorkMinutes;
                if (lunchStartedAt != null || sessionStartedAt == null) {
                    return closed;
                }
                LocalDateTime end = now;
                if (employee != null && !employee.isSiteVisitor()) {
                    LocalDateTime confirmed = AttendanceRules.inactivityMeasuredFrom(lastActivityAt, sessionStartedAt);
                    if (confirmed != null && now.isAfter(confirmed.plusMinutes(AttendanceRules.INACTIVE_LIMIT_MINUTES))) {
                        end = confirmed;
                    }
                }
                return Math.min(AttendanceRules.PRESENCE_MINUTES,
                        closed + AttendanceRules.sessionMinutes(sessionStartedAt, end));
            }
            LocalDateTime deadline = AttendanceRules.automaticLogoutAt(checkInTime);
            boolean earlierDay = deadline != null && attendanceDate != null && attendanceDate.isBefore(now.toLocalDate());
            LocalDateTime end = earlierDay && now.isAfter(deadline) ? deadline : now;
            if (employee != null && !employee.isSiteVisitor()) {
                LocalDateTime confirmed = AttendanceRules.inactivityMeasuredFrom(lastActivityAt, sessionStartedAt);
                if (confirmed == null) {
                    confirmed = checkInTime;
                }
                if (now.isAfter(confirmed.plusMinutes(AttendanceRules.INACTIVE_LIMIT_MINUTES))) {
                    end = confirmed;
                }
            }
            if (end.isBefore(checkInTime)) {
                end = checkInTime;
            }
            int elapsed = AttendanceRules.sessionMinutes(checkInTime, end);
            int breaks = breakMinutes == null ? 0 : breakMinutes;
            int presence = Math.max(0, elapsed - breaks);
            if (!earlierDay || deadline == null || now.isBefore(deadline)) {
                return presence;
            }
            return AttendanceRules.payableWorkMinutes(presence, breaks);
        }
        return workMinutes;
    }

    public void setWorkMinutes(Integer workMinutes) {
        this.workMinutes = workMinutes;
    }

    public Integer getLateArrivalMinutes() {
        return lateArrivalMinutes;
    }

    public void setLateArrivalMinutes(Integer lateArrivalMinutes) {
        this.lateArrivalMinutes = lateArrivalMinutes;
    }

    public Integer getOvertimeMinutes() {
        if (manualLunch && checkOutTime == null && checkInTime != null) {
            int closed = closedWorkMinutes == null ? 0 : closedWorkMinutes;
            int active = 0;

            if (lunchStartedAt == null && sessionStartedAt != null) {
                LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Kolkata"));
                LocalDateTime end = now;

                if (employee != null && !employee.isSiteVisitor()) {
                    LocalDateTime confirmed = AttendanceRules.inactivityMeasuredFrom(
                            lastActivityAt, sessionStartedAt);
                    if (confirmed != null
                            && now.isAfter(confirmed.plusMinutes(
                                    AttendanceRules.INACTIVE_LIMIT_MINUTES))) {
                        end = confirmed;
                    }
                }

                active = AttendanceRules.sessionMinutes(sessionStartedAt, end);
            }

            int lunch = lunchTaken && lunchStartedAt == null
                    ? Math.min(AttendanceRules.LUNCH_MINUTES,
                            Math.max(0, lunchMinutes == null ? 0 : lunchMinutes))
                    : 0;

            long counted = (long) closed + active + lunch;
            return (int) Math.min(Integer.MAX_VALUE,
                    Math.max(0L, counted - AttendanceRules.PRESENCE_MINUTES));
        }
        return overtimeMinutes;
    }

    public void setOvertimeMinutes(Integer overtimeMinutes) {
        this.overtimeMinutes = overtimeMinutes;
    }

    public LocalDateTime getSessionStartedAt() {
        return sessionStartedAt;
    }

    public void setSessionStartedAt(LocalDateTime sessionStartedAt) {
        this.sessionStartedAt = sessionStartedAt;
    }

    public Integer getClosedWorkMinutes() {
        return closedWorkMinutes;
    }

    public void setClosedWorkMinutes(Integer closedWorkMinutes) {
        this.closedWorkMinutes = closedWorkMinutes;
    }

    public Integer getBreakMinutes() {
        return breakMinutes;
    }

    public void setBreakMinutes(Integer breakMinutes) {
        this.breakMinutes = breakMinutes;
    }

    public Integer getLunchMinutes() {
        return lunchMinutes;
    }

    public void setLunchMinutes(Integer lunchMinutes) {
        this.lunchMinutes = Math.max(0, Math.min(60,
                lunchMinutes == null ? 0 : lunchMinutes));
    }

    public boolean isManualLunch() {
        return manualLunch;
    }

    public void setManualLunch(boolean manualLunch) {
        this.manualLunch = manualLunch;
    }

    public LocalDateTime getLunchStartedAt() {
        return lunchStartedAt;
    }

    public void setLunchStartedAt(LocalDateTime lunchStartedAt) {
        this.lunchStartedAt = lunchStartedAt;
    }

    public boolean isLunchTaken() {
        return lunchTaken;
    }

    public void setLunchTaken(boolean lunchTaken) {
        this.lunchTaken = lunchTaken;
    }

    public String getAttendanceStatus() {
        return attendanceStatus;
    }

    public void setAttendanceStatus(String attendanceStatus) {
        this.attendanceStatus = attendanceStatus;
    }

    public LocalDateTime getLastActivityAt() {
        return lastActivityAt;
    }

    public void setLastActivityAt(LocalDateTime lastActivityAt) {
        this.lastActivityAt = lastActivityAt;
    }

    public Integer getSessionIdleMinutes() {
        return sessionIdleMinutes;
    }

    public void setSessionIdleMinutes(Integer sessionIdleMinutes) {
        this.sessionIdleMinutes = sessionIdleMinutes;
    }

    public Boolean getLateWarning() {
        return lateWarning;
    }

    public void setLateWarning(Boolean lateWarning) {
        this.lateWarning = lateWarning;
    }

    public Boolean getYellowFlag() {
        return yellowFlag;
    }

    public void setYellowFlag(Boolean yellowFlag) {
        this.yellowFlag = yellowFlag;
    }

    public Boolean getRedFlag() {
        return redFlag;
    }

    public void setRedFlag(Boolean redFlag) {
        this.redFlag = redFlag;
    }

    public Boolean getBlueFlag() {
        return blueFlag;
    }

    public void setBlueFlag(Boolean blueFlag) {
        this.blueFlag = blueFlag;
    }

    public Integer getDeductedMinutes() {
        return deductedMinutes;
    }

    public void setDeductedMinutes(Integer deductedMinutes) {
        this.deductedMinutes = deductedMinutes;
    }

    public String getPenaltyNote() {
        return penaltyNote;
    }

    public void setPenaltyNote(String penaltyNote) {
        this.penaltyNote = penaltyNote;
    }

    public Boolean getSelfieCaptured() {
        return selfieCaptured;
    }

    public void setSelfieCaptured(Boolean selfieCaptured) {
        this.selfieCaptured = selfieCaptured;
    }

    public String getSiteTitle() {
        return siteTitle;
    }

    public void setSiteTitle(String siteTitle) {
        this.siteTitle = siteTitle;
    }

    public String getSiteLocation() {
        return siteLocation;
    }

    public void setSiteLocation(String siteLocation) {
        this.siteLocation = siteLocation;
    }

    public Double getSiteLatitude() {
        return siteLatitude;
    }

    public void setSiteLatitude(Double siteLatitude) {
        this.siteLatitude = siteLatitude;
    }

    public Double getSiteLongitude() {
        return siteLongitude;
    }

    public void setSiteLongitude(Double siteLongitude) {
        this.siteLongitude = siteLongitude;
    }

    public String getSiteApprovalStatus() {
        return siteApprovalStatus;
    }

    public void setSiteApprovalStatus(String siteApprovalStatus) {
        this.siteApprovalStatus = siteApprovalStatus;
    }

    public String getSiteApproverNote() {
        return siteApproverNote;
    }

    public void setSiteApproverNote(String siteApproverNote) {
        this.siteApproverNote = siteApproverNote;
    }
}
