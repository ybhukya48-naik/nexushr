package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceAuditLog;
import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.AttendanceSelfie;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.repository.AttendanceAuditRepository;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.AttendanceSelfieRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

@Service
public class AttendancePolicyService {

    private final AttendanceRepository attendanceRepository;
    private final AttendanceAuditRepository auditRepository;
    private final AttendanceSelfieRepository selfieRepository;
    private final EmployeeRepository employeeRepository;

    public AttendancePolicyService(
            AttendanceRepository attendanceRepository,
            AttendanceAuditRepository auditRepository,
            AttendanceSelfieRepository selfieRepository,
            EmployeeRepository employeeRepository) {
        this.attendanceRepository = attendanceRepository;
        this.auditRepository = auditRepository;
        this.selfieRepository = selfieRepository;
        this.employeeRepository = employeeRepository;
    }

    public void onCheckIn(AttendanceRecord record, Employee actor, boolean selfieAttached) {
        LocalDateTime now = record.getCheckInTime() == null
                ? LocalDateTime.now(AttendanceService.COMPANY_ZONE)
                : record.getSessionStartedAt() == null
                ? record.getCheckInTime()
                : record.getSessionStartedAt();
        if (record.getSessionStartedAt() != null) {
            now = record.getSessionStartedAt();
        }
        // A new check-in ends the previous automatic-logout marker.
        // The AUTO_LOGOUT audit entry preserves the historical event.
        record.setBlueFlag(false);
        record.setLastActivityAt(now);
        if (AttendanceRules.isLateArrival(record.getCheckInTime().toLocalTime())
                && !Boolean.TRUE.equals(record.getLateWarning())) {
            record.setLateWarning(true);
            record.setLateArrivalMinutes(
                    AttendanceRules.lateArrivalMinutes(record.getCheckInTime().toLocalTime()));
        }
        applyMonthPenalties(record);
        String detail = selfieAttached
                ? "Site check-in with selfie at " + now
                : "Check-in at " + now;
        audit(record, actor, "CHECK_IN", detail);
    }

    public void onCheckOut(AttendanceRecord record, Employee actor) {
        onCheckOut(record, actor, false);
    }

    public void onCheckOut(AttendanceRecord record, Employee actor, boolean lunch) {
        LocalDateTime now = record.getCheckOutTime();
        int gap = AttendanceRules.countableInactiveMinutes(record.getLastActivityAt(), now);
        int idle = zero(record.getSessionIdleMinutes());
        if (Boolean.TRUE.equals(record.getYellowFlag())
                && gap > AttendanceRules.INACTIVE_LIMIT_MINUTES
                && idle <= gap) {
            record.setYellowFlag(false);
        }
        record.setSessionIdleMinutes(0);
        record.setLastActivityAt(now);
        if (lunch) {
            record.setAttendanceStatus("LUNCH");
        }
        applyMonthPenalties(record);
        audit(record, actor, lunch ? "LUNCH_START" : "CHECK_OUT",
                lunch
                        ? "Lunch started at " + now + ". Working hours are paused until check-in."
                        : "Check-out at " + now + ".");
    }

    @Transactional
    public AttendanceRecord heartbeat(Long employeeId) {
        LocalDate today = LocalDate.now(AttendanceService.COMPANY_ZONE);
        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        AttendanceRecord record = attendanceRepository
                .lockByEmployeeAndDate(employeeId, today)
                .orElse(null);
        if (record == null || record.getCheckInTime() == null || record.getCheckOutTime() != null) {
            return record;
        }
        if (record.getLunchStartedAt() != null) {
            return record;
        }
        Employee employee = record.getEmployee();
        if (employee != null && employee.isSiteVisitor()) {
            record.setLastActivityAt(now);
            return attendanceRepository.save(record);
        }
        int gap = AttendanceRules.countableInactiveMinutes(
                AttendanceRules.inactivityMeasuredFrom(record.getLastActivityAt(), record.getSessionStartedAt()),
                now);
        if (gap > AttendanceRules.INACTIVE_LIMIT_MINUTES
                && !AttendanceRules.duringInactivityGrace(now.toLocalTime())) {
            checkoutBecauseDesktopIdle(record);
            return attendanceRepository.save(record);
        }
        if (gap >= AttendanceRules.CLIENT_INACTIVE_MINUTES) {
            // Inactivity threshold reached: mark the session as inactive (yellow flag).
            // Lunch breaks are not classified as inactivity because lunch records have
            // a check-out time and are skipped above.
            markInactiveChrome(record, gap);
        } else if (Boolean.TRUE.equals(record.getYellowFlag())) {
            // Activity resumed: clear the inactivity flag and rebuild monthly penalties.
            record.setYellowFlag(false);
            applyMonthPenalties(record);
        }
        record.setLastActivityAt(now);
        return attendanceRepository.save(record);
    }

    public boolean closeIfHeartbeatExpired(AttendanceRecord record, LocalDateTime now) {
        if (record.getCheckInTime() == null || record.getCheckOutTime() != null
                || record.getLunchStartedAt() != null
                || record.getEmployee() == null || record.getEmployee().isSiteVisitor()) {
            return false;
        }
        LocalDateTime lastConfirmed = AttendanceRules.inactivityMeasuredFrom(
                record.getLastActivityAt(), record.getSessionStartedAt());
        if (lastConfirmed == null) {
            lastConfirmed = record.getCheckInTime();
        }
        if (!now.isAfter(lastConfirmed.plusMinutes(AttendanceRules.INACTIVE_LIMIT_MINUTES))) {
            return false;
        }
        closeAt(record, lastConfirmed,
                "Automatic check-out at the last heartbeat after 30 minutes without a heartbeat.");
        record.setCheckoutReason("AUTOMATIC_HEARTBEAT_EXPIRED");
        return true;
    }

    /**
     * Stops the clock when the desktop has been idle. Work ends at the last
     * activity, so the idle minutes are not added. The next check-in starts a new session.
     */
    public void checkoutBecauseDesktopIdle(AttendanceRecord record) {
        if (record == null || record.getCheckInTime() == null || record.getCheckOutTime() != null) {
            return;
        }

        LocalDateTime sessionStart = record.getSessionStartedAt() != null
                ? record.getSessionStartedAt()
                : record.getCheckInTime();

        LocalDateTime at = AttendanceRules.inactivityMeasuredFrom(
                record.getLastActivityAt(), sessionStart);

        if (at == null || at.isBefore(record.getCheckInTime())) {
            at = record.getCheckInTime();
        }

        int closed = record.getClosedWorkMinutes() == null
                ? 0 : record.getClosedWorkMinutes();

        boolean lunchInProgress = record.getLunchStartedAt() != null;

        if (lunchInProgress) {
            // An unfinished lunch is not counted as paid lunch.
            record.setCheckOutTime(at);
            record.setSessionStartedAt(null);
            record.setLunchStartedAt(null);
            record.setClosedWorkMinutes(closed);
            record.setWorkMinutes(Math.min(
                    AttendanceRules.PRESENCE_MINUTES, closed));
            record.setOvertimeMinutes(0);
            record.setAttendanceStatus("IDLE");
        } else {
            AttendanceDay day = new AttendanceDay();
            day.restore(
                    record.getCheckInTime(),
                    null,
                    sessionStart,
                    closed,
                    record.getBreakMinutes() == null ? 0 : record.getBreakMinutes(),
                    record.getAttendanceStatus());

            try {
                day.checkOut(at);
            } catch (IllegalStateException ex) {
                return;
            }

            record.setCheckOutTime(day.lastCheckOut());
            record.setSessionStartedAt(null);
            record.setClosedWorkMinutes(day.closedWorkMinutes());
            record.setBreakMinutes(day.breakMinutes());
            record.setWorkMinutes(Math.min(
                    AttendanceRules.PRESENCE_MINUTES, day.closedWorkMinutes()));
            record.setLunchStartedAt(null);
            record.setOvertimeMinutes(0);
            record.setAttendanceStatus("IDLE");
        }

        record.setLastActivityAt(at);
        record.setCheckoutReason("AUTOMATIC_DESKTOP_IDLE");
        record.setSessionIdleMinutes(0);

        if (!Boolean.TRUE.equals(record.getYellowFlag())) {
            record.setYellowFlag(true);
            applyMonthPenalties(record);
        }

        audit(record, record.getEmployee(), "IDLE_CHECKOUT",
                "Desktop idle for more than 30 minutes. Checked out at "
                        + at
                        + ". Check in again to continue.");
    }

    public void automaticLogout(AttendanceRecord record) {
        if (record == null || record.getCheckInTime() == null
                || record.getCheckOutTime() != null) {
            return;
        }

        LocalDateTime deadline = AttendanceRules.automaticLogoutAt(
                record.getCheckInTime());

        LocalDateTime checkoutAt = deadline == null
                || record.getCheckInTime().isAfter(deadline)
                ? record.getCheckInTime()
                : deadline;

        closeAt(record, checkoutAt,
                "Automatic check-out at the earlier of 9 hours after check-in or 19:30. The attendance record is kept.");
        record.setCheckoutReason("AUTOMATIC_SCHEDULED_LOGOUT");
    }

    private void closeAt(
            AttendanceRecord record,
            LocalDateTime checkoutAt,
            String detail) {
        closeAt(record, checkoutAt, detail, true);
    }

    private void closeAt(
            AttendanceRecord record,
            LocalDateTime checkoutAt,
            String detail,
            boolean flagAutomaticLogout) {

        AttendanceDay day = new AttendanceDay();

        int closed = record.getClosedWorkMinutes() == null
                ? 0 : record.getClosedWorkMinutes();

        boolean lunchInProgress = record.getLunchStartedAt() != null;

        if (lunchInProgress) {
            // Do not count an unfinished lunch.
            record.setCheckOutTime(checkoutAt);
            record.setSessionStartedAt(null);
            record.setLunchStartedAt(null);
            record.setClosedWorkMinutes(closed);
            record.setWorkMinutes(Math.min(
                    AttendanceRules.PRESENCE_MINUTES, closed));
            record.setOvertimeMinutes(0);
            record.setAttendanceStatus("CLOSED");
        } else {
            day.restore(
                    record.getCheckInTime(),
                    record.getCheckOutTime(),
                    record.getSessionStartedAt(),
                    closed,
                    record.getBreakMinutes() == null ? 0 : record.getBreakMinutes(),
                    record.getAttendanceStatus());

            try {
                day.checkOut(checkoutAt);

                record.setCheckOutTime(day.lastCheckOut());
                record.setSessionStartedAt(null);
                record.setClosedWorkMinutes(day.closedWorkMinutes());
                record.setBreakMinutes(day.breakMinutes());
                record.setWorkMinutes(Math.min(
                        AttendanceRules.PRESENCE_MINUTES, day.closedWorkMinutes()));
                record.setLunchStartedAt(null);
                record.setOvertimeMinutes(0);
                record.setAttendanceStatus("CLOSED");
            } catch (IllegalStateException ex) {
                if (record.getCheckOutTime() == null) {
                    record.setCheckOutTime(checkoutAt);
                }
                record.setSessionStartedAt(null);
                record.setLunchStartedAt(null);
                record.setAttendanceStatus("BLUE_FLAG");
            }
        }

        if (flagAutomaticLogout) {
            record.setBlueFlag(true);
            applyMonthPenalties(record);
        }

        record.setLastActivityAt(checkoutAt);

        audit(record, record.getEmployee(),
                flagAutomaticLogout ? "AUTO_LOGOUT" : "WORK_TARGET_CHECKOUT",
                detail);
    }
    public void markMissingLogout(AttendanceRecord record) {
        automaticLogout(record);
    }

    public void markInactiveChrome(AttendanceRecord record, int gap) {
        if (Boolean.TRUE.equals(record.getYellowFlag())) {
            return;
        }
        record.setYellowFlag(true);
        record.setSessionIdleMinutes(zero(record.getSessionIdleMinutes()) + gap);
        applyMonthPenalties(record);
        audit(record, record.getEmployee(), "YELLOW_FLAG",
                "Client inactivity threshold reached: no activity was recorded for " + gap
                    + " minutes (yellow warning threshold: 3 minutes). This warning does not automatically check out the employee. Automatic desktop-idle checkout uses the separate 30-minute threshold. Three yellow flags in a month trigger the existing half-day deduction.");
    }

    public void markMissedLunchReturn(AttendanceRecord record) {
        if (Boolean.TRUE.equals(record.getRedFlag()) || record.getCheckInTime() == null) {
            return;
        }
        record.setRedFlag(true);
        applyMonthPenalties(record);
        audit(record, record.getEmployee(), "RED_FLAG",
                "Did not resume within 15 minutes after the 1:00-1:45 lunch. Three red flags deduct half a day.");
    }

    @Transactional
    public AttendanceRecord saveSelfie(
            Long employeeId,
            LocalDate date,
            String contentType,
            byte[] bytes,
            String punchType) {
        if (bytes == null || bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A site selfie photo is required");
        }
        if (bytes.length > 2_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selfie must be smaller than 2 MB");
        }
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selfie must be an image");
        }
        String storedPunch = punchType == null || punchType.isBlank() ? "CHECK_IN" : punchType;
        AttendanceSelfie selfie = selfieRepository
                .findByEmployeeIdAndAttendanceDateAndPunchType(employeeId, date, storedPunch)
                .orElseGet(AttendanceSelfie::new);
        selfie.setEmployeeId(employeeId);
        selfie.setAttendanceDate(date);
        selfie.setPunchType(storedPunch);
        selfie.setContentType(contentType);
        selfie.setImageData(bytes);
        selfie.setCapturedAt(LocalDateTime.now(AttendanceService.COMPANY_ZONE));
        selfieRepository.save(selfie);
        return attendanceRepository.findByEmployee_IdAndAttendanceDate(employeeId, date).orElse(null);
    }

    public List<AttendanceAuditLog> auditTrail(Long employeeId) {
        if (employeeId == null) {
            return auditRepository.findTop200ByOrderByCreatedAtDesc();
        }
        return auditRepository.findTop100ByEmployeeIdOrderByCreatedAtDesc(employeeId);
    }

    void applyMonthPenalties(AttendanceRecord record) {
        if (record == null
                || record.getEmployee() == null
                || record.getEmployee().getId() == null
                || record.getAttendanceDate() == null) {
            return;
        }

        YearMonth month = YearMonth.from(record.getAttendanceDate());

        List<AttendanceRecord> rows = new ArrayList<>(
                attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                        record.getEmployee().getId(),
                        month.atDay(1),
                        month.atEndOfMonth()));

        if (record.getId() != null) {
            rows.removeIf(row -> record.getId().equals(row.getId()));
        }

        rows.add(record);

        rows.sort(
                java.util.Comparator
                        .comparing(AttendanceRecord::getAttendanceDate)
                        .thenComparing(
                                AttendanceRecord::getId,
                                java.util.Comparator.nullsLast(Long::compareTo)));

        // Clear previous monthly allocations before rebuilding them.
        for (AttendanceRecord row : rows) {
            row.setDeductedMinutes(0);
            row.setPenaltyNote(null);
        }

        List<AttendanceRecord> lateFlags = rows.stream()
                .filter(row -> Boolean.TRUE.equals(row.getLateWarning()))
                .toList();

        List<AttendanceRecord> yellowFlags = rows.stream()
                .filter(row -> Boolean.TRUE.equals(row.getYellowFlag()))
                .toList();

        List<AttendanceRecord> redFlags = rows.stream()
                .filter(row -> Boolean.TRUE.equals(row.getRedFlag()))
                .toList();

        int threshold = AttendanceRules.WARNINGS_BEFORE_PENALTY;

        for (int i = threshold - 1; i < lateFlags.size(); i += threshold) {
            addMonthlyPenalty(
                    lateFlags.get(i),
                    AttendanceRules.LATE_DEDUCT_MINUTES,
                    "Every 3 late arrivals: 2 hours deducted.");
        }

        for (int i = threshold - 1; i < yellowFlags.size(); i += threshold) {
            addMonthlyPenalty(
                    yellowFlags.get(i),
                    AttendanceRules.HALF_DAY_MINUTES,
                    "Every 3 yellow inactivity flags: half day deducted.");
        }

        for (int i = threshold - 1; i < redFlags.size(); i += threshold) {
            addMonthlyPenalty(
                    redFlags.get(i),
                    AttendanceRules.HALF_DAY_MINUTES,
                    "Every 3 red lunch-return flags: half day deducted.");
        }

        attendanceRepository.saveAll(rows);
    }

    private void addMonthlyPenalty(
            AttendanceRecord record,
            int minutes,
            String reason) {

        record.setDeductedMinutes(
                zero(record.getDeductedMinutes()) + minutes);

        String existing = record.getPenaltyNote();

        record.setPenaltyNote(
                existing == null || existing.isBlank()
                        ? reason
                        : existing + " " + reason);
    }

    private void audit(AttendanceRecord record, Employee actor, String action, String detail) {
        if (record.getEmployee() == null || record.getEmployee().getId() == null) {
            return;
        }
        Employee storedActor = actor;
        if (storedActor != null && storedActor.getId() != null && storedActor.getFullName() == null) {
            storedActor = employeeRepository.findById(storedActor.getId()).orElse(storedActor);
        }
        AttendanceAuditLog log = new AttendanceAuditLog();
        log.setEmployeeId(record.getEmployee().getId());
        log.setActorEmployeeId(storedActor == null ? record.getEmployee().getId() : storedActor.getId());
        log.setActorName(storedActor == null || storedActor.getFullName() == null
                ? "System"
                : storedActor.getFullName());
        log.setAction(action);
        log.setDetail(detail);
        log.setAttendanceDate(record.getAttendanceDate());
        log.setCreatedAt(LocalDateTime.now(AttendanceService.COMPANY_ZONE));
        auditRepository.save(log);
    }

    private static int zero(Integer value) {
        return value == null ? 0 : value;
    }
}
