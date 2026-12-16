package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Employee;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

public final class PayrollDeductionPolicy {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal PF_AMOUNT = BigDecimal.valueOf(1800);
    private static final BigDecimal INSURANCE_AMOUNT = BigDecimal.valueOf(390);
    private static final BigDecimal PT_150 = BigDecimal.valueOf(150);
    private static final BigDecimal PT_200 = BigDecimal.valueOf(200);
    private static final BigDecimal LIMIT_15000 = BigDecimal.valueOf(15000);
    private static final BigDecimal LIMIT_20000 = BigDecimal.valueOf(20000);

    private static final Set<String> GORLE_PF_EMPLOYEES = Set.of(
            "gunduashwini",
            "lingamaral swathi".replace(" ", ""),
            "lingamurlaswathi",
            "hanumannaik",
            "dushyanth",
            "dusiyanth",
            "pavankalyan",
            "sravanthi",
            "syedkhajaabrar",
            "syedklajaabrar",
            "bganesh",
            "mallesh",
            "maddumayank"
    );

    private static final Set<String> CYOND_PF_EMPLOYEES = Set.of(
            "pavan",
            "sitharam",
            "ranganath",
            "ranganadh"
    );

    private PayrollDeductionPolicy() {
    }

    public record Components(BigDecimal pf, BigDecimal insurance, BigDecimal pt) {
    }

    public static Components calculate(Employee employee, BigDecimal monthlyGross) {
        boolean intern = isIntern(employee);

        if (intern) {
            return new Components(ZERO, ZERO, ZERO);
        }

        BigDecimal gross = monthlyGross == null ? ZERO : monthlyGross.max(ZERO);

        if (gross.signum() == 0) {
            return new Components(ZERO, ZERO, ZERO);
        }

        BigDecimal insurance = INSURANCE_AMOUNT;
        BigDecimal pt = gross.compareTo(LIMIT_15000) <= 0
                ? ZERO
                : gross.compareTo(LIMIT_20000) <= 0
                ? PT_150
                : PT_200;

        BigDecimal pf = ZERO;
        if (employee != null) {
            String companyCode = employee.getCompanyCode();
            String employeeName = normalize(employee.getFullName());

            if (HoursPayPolicy.gorle(companyCode)
                    && GORLE_PF_EMPLOYEES.contains(employeeName)) {
                pf = PF_AMOUNT;
            } else if (companyCode != null
                    && companyCode.toUpperCase(Locale.ROOT).contains("CYOND")
                    && CYOND_PF_EMPLOYEES.contains(employeeName)) {
                pf = PF_AMOUNT;
            }
        }

        return new Components(pf, insurance, pt);
    }

    private static boolean isIntern(Employee employee) {
        if (employee == null) {
            return false;
        }

        String code = employee.getEmployeeCode();
        String designation = employee.getDesignation();

        return (code != null && code.trim().toUpperCase(Locale.ROOT).startsWith("INT-"))
                || (designation != null
                && designation.toLowerCase(Locale.ROOT).contains("intern"));
    }

    private static String normalize(String value) {
        return value == null
                ? ""
                : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
