package com.zidio.nexushr.service;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.Set;

/**
 * Office day for CYOND and Gorle Group.
 * Shift starts at 09:30. 09:30-10:15 is the arrival buffer.
 * 10:16 onward is a late arrival.
 * A day is 9 hours from check-in: 8 hours of work and 1 flexible lunch hour.
 * The employee chooses when to take that hour. It is not fixed at 1:00.
 */
public final class AttendanceRules {

    public static final LocalTime SHIFT_START = LocalTime.of(9, 30);
    public static final LocalTime BUFFER_END = LocalTime.of(10, 15);
    public static final LocalTime LUNCH_START = LocalTime.of(13, 0);
    public static final LocalTime LUNCH_END = LocalTime.of(13, 45);
    public static final LocalTime LUNCH_RETURN_DEADLINE = LocalTime.of(14, 0);

    public static final int WORK_MINUTES = 8 * 60;
    public static final int LUNCH_MINUTES = 60;
    public static final int PRESENCE_MINUTES = 9 * 60;
    public static final int CLIENT_INACTIVE_MINUTES = 3;
    public static final int INACTIVE_LIMIT_MINUTES = 30;
    public static final int WARNINGS_BEFORE_PENALTY = 3;
    public static final int LATE_DEDUCT_MINUTES = 2 * 60;
    public static final int HALF_DAY_MINUTES = WORK_MINUTES / 2;

    private static final Set<MonthDay> PUBLIC_HOLIDAYS = Set.of(
            MonthDay.of(1, 26),
            MonthDay.of(8, 15),
            MonthDay.of(10, 2),
            MonthDay.of(12, 25)
    );

    private AttendanceRules() {
    }

    public static boolean isLateArrival(LocalTime time) {
        return time != null && time.isAfter(BUFFER_END);
    }

    public static int lateArrivalMinutes(LocalTime time) {
        if (!isLateArrival(time)) {
            return 0;
        }
        return (int) Duration.between(SHIFT_START, time).toMinutes();
    }

    public static boolean isPublicHoliday(LocalDate date) {
        return date != null && PUBLIC_HOLIDAYS.contains(MonthDay.from(date));
    }

    public static boolean isWorkingDay(LocalDate date, boolean gorle) {
        if (date == null || date.getDayOfWeek() == DayOfWeek.SUNDAY || isPublicHoliday(date)) {
            return false;
        }
        return !(gorle && HoursPayPolicy.isSecondSaturday(date));
    }

    public static int lunchOverlapMinutes(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null || !end.isAfter(start)) {
            return 0;
        }
        LocalDateTime lunchStart = start.toLocalDate().atTime(LUNCH_START);
        LocalDateTime lunchEnd = start.toLocalDate().atTime(LUNCH_END);
        LocalDateTime from = start.isAfter(lunchStart) ? start : lunchStart;
        LocalDateTime to = end.isBefore(lunchEnd) ? end : lunchEnd;
        if (!to.isAfter(from)) {
            return 0;
        }
        long minutes = Duration.between(from, to).toMinutes();
        return minutes > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) minutes;
    }

    public static int sessionMinutes(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null || end.isBefore(start)) {
            return 0;
        }
        long raw = Duration.between(start, end).toMinutes();
        if (raw > Integer.MAX_VALUE) {
            raw = Integer.MAX_VALUE;
        }
        return (int) raw;
    }

    /**
     * Counts active work only. Completed lunch is added separately.
     */
    public static int payableWorkMinutes(int activeWorkMinutes, int breakMinutes) {
        return Math.min(PRESENCE_MINUTES, Math.max(0, activeWorkMinutes));
    }

    /**
     * Counts active work plus actual completed lunch, without the payable-day cap.
     * Overtime is calculated from this value; salary remains capped separately.
     */
    public static int countedMinutes(
            int activeWorkMinutes, int completedLunchMinutes, boolean lunchCompleted) {
        long active = Math.max(0, activeWorkMinutes);
        long lunch = lunchCompleted
                ? Math.min(LUNCH_MINUTES, Math.max(0, completedLunchMinutes))
                : 0;
        return (int) Math.min(Integer.MAX_VALUE, active + lunch);
    }

    /**
     * Counts active work plus actual completed lunch, capped at 9 hours.
     */
    public static int payableWorkMinutes(
            int activeWorkMinutes, int completedLunchMinutes, boolean lunchCompleted) {
        return Math.min(PRESENCE_MINUTES,
                countedMinutes(activeWorkMinutes, completedLunchMinutes, lunchCompleted));
    }

    public static int workedMinutes(LocalDateTime start, LocalDateTime end) {
        return Math.min(PRESENCE_MINUTES, sessionMinutes(start, end));
    }
    public static boolean duringLunch(LocalTime time) {
        return time != null && !time.isBefore(LUNCH_START) && time.isBefore(LUNCH_END);
    }

    public static int countableInactiveMinutes(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null || !to.isAfter(from)) {
            return 0;
        }
        long raw = Duration.between(from, to).toMinutes();
        return raw > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) raw;
    }

    /** Idle is measured only inside the current check-in. Time before it is the lunch break. */
    public static LocalDateTime inactivityMeasuredFrom(LocalDateTime lastActivity, LocalDateTime sessionStartedAt) {
        if (sessionStartedAt == null) {
            return lastActivity;
        }
        if (lastActivity == null || lastActivity.isBefore(sessionStartedAt)) {
            return sessionStartedAt;
        }
        return lastActivity;
    }

    public static boolean duringInactivityGrace(LocalTime time) {
        return false;
    }

    /**
     * A forgotten check-out closes 30 minutes after the scheduled end of the
     * working period. The working period is 9 hours from check-in (8 hours of
     * work plus the flexible lunch hour), so an employee who forgets to check
     * out is closed at check-in + 9h30m. This gives a 30-minute grace window
     * after the scheduled end before the session is automatically closed, and
     * the close is recorded as an automatic check-out (no extra working hours
     * are added beyond the 8-hour payable day).
     */
    public static LocalDateTime automaticLogoutAt(LocalDateTime checkIn) {
        if (checkIn == null) {
            return null;
        }

        LocalDateTime nineHoursAfterCheckIn =
                checkIn.plusMinutes(PRESENCE_MINUTES);

        LocalDateTime companyCutoff =
                checkIn.toLocalDate().atTime(19, 30);

        return nineHoursAfterCheckIn.isBefore(companyCutoff)
                ? nineHoursAfterCheckIn
                : companyCutoff;
    }

    /** The person is still at the computer after the 9 hours, so extra time can be checked out manually. */
    public static boolean stillWorkingPastFullDay(
            LocalDateTime checkIn,
            LocalDateTime lastActivity,
            LocalDateTime now) {
        LocalDateTime deadline = automaticLogoutAt(checkIn);
        if (deadline == null || now == null || lastActivity == null || now.isBefore(deadline)) {
            return false;
        }
        return !lastActivity.isBefore(deadline.minusMinutes(INACTIVE_LIMIT_MINUTES));
    }

    /** A day is finished after check-out, or on a later day once 9 hours from check-in have passed. */
    public static boolean dayComplete(
            LocalDateTime checkIn,
            LocalDateTime checkOut,
            LocalDate attendanceDate,
            LocalDateTime now) {
        if (checkIn == null) {
            return false;
        }
        if (checkOut != null) {
            return true;
        }
        LocalDateTime deadline = automaticLogoutAt(checkIn);
        if (deadline == null || now == null || now.isBefore(deadline)) {
            return false;
        }
        return attendanceDate != null && attendanceDate.isBefore(now.toLocalDate());
    }

    /** Hours that count toward the month total. An open day stays out until it is finished. */
    public static int finishedDayMinutes(
            LocalDateTime checkIn,
            LocalDateTime checkOut,
            LocalDate attendanceDate,
            int storedWorkMinutes,
            int breakMinutes,
            LocalDateTime now) {
        if (!dayComplete(checkIn, checkOut, attendanceDate, now)) {
            return 0;
        }
        int activeMinutes = countedWorkMinutes(
                checkIn, checkOut, attendanceDate, storedWorkMinutes, breakMinutes, now);
        return payableWorkMinutes(activeMinutes, breakMinutes);
    }

    /**
     * Payable working minutes for payroll calculation, including an open day in progress
     * (capped at 8 working hours per day, after flexible lunch).
     */
    public static int payrollDayMinutes(
            LocalDateTime checkIn,
            LocalDateTime checkOut,
            LocalDate attendanceDate,
            int storedWorkMinutes,
            int breakMinutes,
            LocalDateTime now) {
        if (checkIn == null) {
            return 0;
        }
        if (checkOut != null) {
            return payableWorkMinutes(storedWorkMinutes, breakMinutes);
        }
        int raw = countedWorkMinutes(checkIn, null, attendanceDate, storedWorkMinutes, breakMinutes, now);
        int payable = payableWorkMinutes(raw, breakMinutes);
        return Math.min(PRESENCE_MINUTES, payable);
    }

    public static int payrollMinutes(com.zidio.nexushr.domain.AttendanceRecord record, LocalDateTime now) {
        if (record == null || now == null) {
            return 0;
        }

        if (record.getAttendanceDate() != null
                && record.getAttendanceDate().isAfter(now.toLocalDate())) {
            return 0;
        }

        int breakMinutes = Math.max(0,
                record.getBreakMinutes() == null ? 0 : record.getBreakMinutes());

        // A closed day receives the finalized unused-lunch credit.
        if (record.getCheckOutTime() != null) {
            int activeMinutes = Math.max(0,
                    record.getWorkMinutes() == null ? 0 : record.getWorkMinutes());
            if (record.isManualLunch()) {
                int completedLunchMinutes =
                        record.isLunchTaken() && record.getLunchStartedAt() == null
                                ? Math.min(LUNCH_MINUTES, Math.max(0,
                                        record.getLunchMinutes() == null
                                                ? 0 : record.getLunchMinutes()))
                                : 0;
                return Math.min(PRESENCE_MINUTES,
                        activeMinutes + completedLunchMinutes);
            }
            return payableWorkMinutes(activeMinutes, breakMinutes);
        }

        // New manual-lunch records store active work separately.
// Add only lunch time that has actually been completed.
        if (record.isManualLunch()) {
            int completedLunchMinutes =
                    record.isLunchTaken() && record.getLunchStartedAt() == null
                            ? Math.min(LUNCH_MINUTES, Math.max(0,
                                    record.getLunchMinutes() == null
                                            ? 0 : record.getLunchMinutes()))
                            : 0;

            if (record.getCheckInTime() == null) {
                int storedMinutes = Math.max(0,
                        record.getWorkMinutes() == null ? 0 : record.getWorkMinutes());
                return Math.min(PRESENCE_MINUTES,
                        storedMinutes + completedLunchMinutes);
            }

            int closedMinutes = Math.max(0,
                    record.getClosedWorkMinutes() == null
                            ? 0 : record.getClosedWorkMinutes());

            LocalDateTime sessionStart = record.getSessionStartedAt();

            if (sessionStart == null || record.getLunchStartedAt() != null) {
                return Math.min(PRESENCE_MINUTES,
                        closedMinutes + completedLunchMinutes);
            }

            LocalDateTime end = now;

            if (record.getEmployee() != null
                    && !record.getEmployee().isSiteVisitor()) {
                LocalDateTime confirmed = inactivityMeasuredFrom(
                        record.getLastActivityAt(), sessionStart);

                if (confirmed != null
                        && now.isAfter(confirmed.plusMinutes(INACTIVE_LIMIT_MINUTES))) {
                    end = confirmed;
                }
            }

            int currentSessionMinutes = sessionMinutes(sessionStart, end);

            return Math.min(PRESENCE_MINUTES,
                    closedMinutes + currentSessionMinutes + completedLunchMinutes);
        }

        // Preserve the existing calculation for legacy non-manual-lunch records.
        LocalDateTime checkIn = record.getCheckInTime();
        if (checkIn == null) {
            return 0;
        }

        LocalDateTime end = now;

        LocalDateTime deadline = automaticLogoutAt(checkIn);
        if (deadline != null
                && end.isAfter(deadline)
                && record.getAttendanceDate() != null
                && record.getAttendanceDate().isBefore(now.toLocalDate())) {
            end = deadline;
        }

        int attendanceMinutes = sessionMinutes(checkIn, end);
        return Math.min(PRESENCE_MINUTES, Math.max(0, attendanceMinutes));
    }
    /**
     * A finished day uses the stored minutes. An open check-in counts from
     * that check-in until now. A forgotten day from before today stops at
     * 9 hours after check-in, so it does not keep adding overnight.
     */
    public static int countedWorkMinutes(
            LocalDateTime checkIn,
            LocalDateTime checkOut,
            LocalDate attendanceDate,
            int storedWorkMinutes,
            int breakMinutes,
            LocalDateTime now) {
        if (checkIn == null) {
            return 0;
        }
        if (checkOut != null) {
            return Math.max(0, storedWorkMinutes);
        }
        LocalDateTime end = now == null ? checkIn : now;
        LocalDateTime cap = automaticLogoutAt(checkIn);
        if (cap != null && end.isAfter(cap) && attendanceDate != null && attendanceDate.isBefore(end.toLocalDate())) {
            end = cap;
        }
        if (!end.isAfter(checkIn)) {
            return Math.max(0, storedWorkMinutes);
        }
        long presence = Duration.between(checkIn, end).toMinutes();
        return Math.min(PRESENCE_MINUTES, (int) Math.max(0, presence - Math.max(0, breakMinutes)));
    }
}