package com.zidio.nexushr.web.dto;

import java.math.BigDecimal;
import java.util.List;

public record PayrollAutoComponentsResponse(
        Long employeeId,
        String employeeCode,
        String payMonth,
        BigDecimal monthlyCtc,
        int businessDays,
        int presentDays,
        int actualWorkingDays,
        int expectedWorkMinutes,
        int workedMinutes,
        int payableWorkedMinutes,
        Integer todayWorkedMinutes,
        int approvedCasualLeaveMinutes,
        int paidLeaveMinutes,
        int shortfallMinutes,
        int overtimeMinutes,
        BigDecimal dailyEarnings,
        BigDecimal dailyWorkingHours,
        BigDecimal overtimeAmount,
        BigDecimal leaveDeduction,
        int unpaidLeaveMinutes,
        BigDecimal unpaidLeaveDeduction,
        BigDecimal monthlyPayable,
        int attendancePenaltyMinutes,
        long lateFlagCount,
        long yellowFlagCount,
        long redFlagCount,
        List<AttendancePenaltyDetail> attendancePenaltyDetails,
        BigDecimal attendancePenaltyDeduction) {
}

