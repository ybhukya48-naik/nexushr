package com.zidio.nexushr.web.dto;

import java.util.List;

public record AttendanceMonthlySummaryResponse(
        String payMonth,
        int standardDailyMinutes,
        int businessDays,
        int cyondBusinessDays,
        int gorleBusinessDays,
        long totalEmployees,
        long totalWorkedMinutes,
        long totalExpectedMinutes,
        long totalShortfallMinutes,
        List<AttendanceMonthlyEmployeeSummary> employees) {
}
