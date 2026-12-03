package com.zidio.nexushr.web.dto;

import java.math.BigDecimal;

public record PayrollEditRequest(
        BigDecimal basicSalary,
        BigDecimal hra,
        BigDecimal conveyance,
        BigDecimal medical,
        BigDecimal otherAllowance,
        BigDecimal bonus,
        BigDecimal pf,
        BigDecimal esi,
        BigDecimal pt,
        BigDecimal tds,
        BigDecimal leaveDeduction,
        BigDecimal otherDeductions
) {
}