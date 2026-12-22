package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.LeaveRequest;
import com.zidio.nexushr.domain.LeaveStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UnpaidLeaveCalculatorTest {

    private final LocalDate start = LocalDate.of(2026, 9, 1);
    private final LocalDate end = LocalDate.of(2026, 9, 30);
    private final LocalDateTime now = LocalDateTime.of(2026, 10, 1, 0, 0);

    private LeaveRequest leave(int day, String type, LeaveStatus status, boolean half) {
        LeaveRequest leave = new LeaveRequest();
        leave.setStartDate(start.withDayOfMonth(day));
        leave.setEndDate(start.withDayOfMonth(day));
        leave.setLeaveType(type);
        leave.setStatus(status);
        leave.setHalfDay(half);
        return leave;
    }

    private int calculate(List<LeaveRequest> leaves, List<AttendanceRecord> attendance,
                          boolean gorle, Set<LocalDate> holidays) {
        return UnpaidLeaveCalculator.calculate(
                leaves, attendance, start, end, gorle, holidays, now);
    }

    @Test
    void secondCasualLeaveDayIsUnpaidForCyond() {
        List<LeaveRequest> leaves = List.of(
                leave(1, "CASUAL", LeaveStatus.APPROVED, false),
                leave(2, "CASUAL", LeaveStatus.APPROVED, false));

        assertThat(calculate(leaves, List.of(), false, Set.of()))
                .isEqualTo(540);
    }

    @Test
    void secondCasualLeaveDayIsUnpaidForGorle() {
        List<LeaveRequest> leaves = List.of(
                leave(1, "CASUAL", LeaveStatus.APPROVED, false),
                leave(2, "CASUAL", LeaveStatus.APPROVED, false),
                leave(3, "CASUAL", LeaveStatus.APPROVED, false));

        assertThat(calculate(leaves, List.of(), true, Set.of()))
                .isEqualTo(1080);
    }

    @Test
    void earnedAndLopLeaveAreUnpaid() {
        List<LeaveRequest> leaves = List.of(
                leave(1, "EARNED", LeaveStatus.APPROVED, false),
                leave(2, "LOP", LeaveStatus.APPROVED, false));

        assertThat(calculate(leaves, List.of(), false, Set.of()))
                .isEqualTo(1080);
    }

    @Test
    void halfDayEarnedLeaveDeductsFourHours() {
        List<LeaveRequest> leaves = List.of(
                leave(1, "EARNED", LeaveStatus.APPROVED, true));

        assertThat(calculate(leaves, List.of(), false, Set.of()))
                .isEqualTo(270);
    }

    @Test
    void actualWorkOnLeaveDateReducesUnpaidMinutes() {
        AttendanceRecord attendance = new AttendanceRecord();
        attendance.setAttendanceDate(start);
        attendance.setManualLunch(true);
        attendance.setWorkMinutes(120);

        List<LeaveRequest> leaves = List.of(
                leave(1, "EARNED", LeaveStatus.APPROVED, false));

        assertThat(calculate(leaves, List.of(attendance), false, Set.of()))
                .isEqualTo(420);
    }

    @Test
    void pendingLeaveAndNonWorkingDaysAreIgnored() {
        List<LeaveRequest> leaves = List.of(
                leave(1, "EARNED", LeaveStatus.PENDING, false),
                leave(2, "EARNED", LeaveStatus.APPROVED, false),
                leave(6, "LOP", LeaveStatus.APPROVED, false));

        assertThat(calculate(leaves, List.of(), false, Set.of(start.withDayOfMonth(2))))
                .isZero();
    }
}
