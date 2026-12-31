package com.zidio.nexushr.web.dto;

import java.time.LocalDate;

public record AttendancePenaltyDetail(
        LocalDate attendanceDate,
        boolean lateWarning,
        boolean yellowFlag,
        boolean redFlag,
        int deductedMinutes,
        String penaltyNote) {
}