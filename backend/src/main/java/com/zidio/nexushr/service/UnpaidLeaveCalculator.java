package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.LeaveRequest;
import com.zidio.nexushr.domain.LeaveStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class UnpaidLeaveCalculator {

    private UnpaidLeaveCalculator() {
    }

    public static int calculate(
            List<LeaveRequest> leaves,
            List<AttendanceRecord> attendance,
            LocalDate start,
            LocalDate end,
            boolean gorle,
            Set<LocalDate> holidays,
            LocalDateTime now) {

        Map<LocalDate, Integer> workedByDate = new HashMap<>();

        for (AttendanceRecord record : attendance) {
            if (record.getAttendanceDate() == null) {
                continue;
            }

            int worked = Math.max(0,
                    AttendanceRules.payrollMinutes(record, now)
                            - (record.getDeductedMinutes() == null
                            ? 0 : record.getDeductedMinutes()));

            workedByDate.merge(record.getAttendanceDate(), worked, Integer::sum);
        }

        List<LeaveRequest> approved = leaves.stream()
                .filter(leave -> leave.getStatus() == LeaveStatus.APPROVED)
                .filter(leave -> leave.getStartDate() != null
                        && leave.getEndDate() != null)
                .filter(leave -> {
                    String type = leave.getLeaveType();
                    return type != null && (
                            type.equalsIgnoreCase("CASUAL")
                                    || type.equalsIgnoreCase("EARNED")
                                    || type.equalsIgnoreCase("LOP"));
                })
                .sorted(Comparator.comparing(LeaveRequest::getStartDate)
                        .thenComparing(LeaveRequest::getEndDate))
                .toList();

        int casualAllowance = HoursPayPolicy.PAID_WORK_MINUTES * (gorle ? 2 : 1);
        Map<LocalDate, Integer> unpaidByDate = new HashMap<>();

        for (LeaveRequest leave : approved) {
            LocalDate first = leave.getStartDate().isAfter(start)
                    ? leave.getStartDate() : start;
            LocalDate last = leave.getEndDate().isBefore(end)
                    ? leave.getEndDate() : end;

            for (LocalDate day = first;
                 !day.isAfter(last) && !day.isAfter(now.toLocalDate());
                 day = day.plusDays(1)) {

                if (!AttendanceRules.isWorkingDay(day, gorle)
                        || holidays.contains(day)) {
                    continue;
                }

                int requestedMinutes = leave.isHalfDay()
                        ? HoursPayPolicy.PAYROLL_HALF_DAY_MINUTES
                        : HoursPayPolicy.PAID_WORK_MINUTES;

                String type = leave.getLeaveType();
                int unpaidMinutes;

                if ("CASUAL".equalsIgnoreCase(type)) {
                    int paidMinutes = Math.min(casualAllowance, requestedMinutes);
                    casualAllowance -= paidMinutes;
                    unpaidMinutes = requestedMinutes - paidMinutes;
                } else {
                    unpaidMinutes = requestedMinutes;
                }

                if (unpaidMinutes > 0) {
                    unpaidByDate.merge(day, unpaidMinutes, Math::max);
                }
            }
        }

        return unpaidByDate.entrySet().stream()
                .mapToInt(entry -> Math.max(0,
                        Math.min(HoursPayPolicy.PAID_WORK_MINUTES, entry.getValue())
                                - Math.min(HoursPayPolicy.PAID_WORK_MINUTES,
                                workedByDate.getOrDefault(entry.getKey(), 0))))
                .sum();
    }
}
