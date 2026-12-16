package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.CompanyHoliday;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoursPayPolicyTest {

    private static final int[] CYOND_DAYS = {
            23, 24, 26, 25, 26, 25, 27, 25, 26, 24, 26, 26
    };

    private static final int[] GORLE_DAYS = {
            22, 23, 25, 24, 25, 24, 26, 24, 25, 23, 25, 25
    };

    private static final Set<LocalDate> HOLIDAYS_2027 = Set.of(
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 1, 15),
            LocalDate.of(2027, 1, 26),
            LocalDate.of(2027, 3, 10),
            LocalDate.of(2027, 4, 7),
            LocalDate.of(2027, 6, 7),
            LocalDate.of(2027, 8, 4),
            LocalDate.of(2027, 10, 2),
            LocalDate.of(2027, 10, 29),
            LocalDate.of(2027, 12, 25)
    );

    @Test
    void gorleSecondSaturdayIsNotARequiredDay() {
        LocalDate october = LocalDate.of(2026, 10, 10);
        assertTrue(HoursPayPolicy.isSecondSaturday(october));

        int cyond = HoursPayPolicy.expectedMinutes(
                LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 31),
                false);
        int gorle = HoursPayPolicy.expectedMinutes(
                LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 31),
                true);

        assertEquals(HoursPayPolicy.DAY_MINUTES, cyond - gorle);
    }

    @Test
    void cyond2027MonthlyWorkingDaysAndPaidHoursAreCorrect() {
        for (int month = 1; month <= 12; month++) {
            LocalDate start = LocalDate.of(2027, month, 1);
            LocalDate end = start.withDayOfMonth(start.lengthOfMonth());

            int expectedMinutes = HoursPayPolicy.expectedMinutes(
                    start, end, false, HOLIDAYS_2027);
            int paidMinutes = HoursPayPolicy.expectedPaidMinutes(
                    start, end, false, HOLIDAYS_2027);

            assertEquals(CYOND_DAYS[month - 1] * 540, expectedMinutes,
                    "CYOND expected minutes for month " + month);
            assertEquals(CYOND_DAYS[month - 1] * 9 * 60, paidMinutes,
                    "CYOND paid minutes for month " + month);
        }
    }

    @Test
    void gorle2027MonthlyWorkingDaysAndPaidHoursAreCorrect() {
        for (int month = 1; month <= 12; month++) {
            LocalDate start = LocalDate.of(2027, month, 1);
            LocalDate end = start.withDayOfMonth(start.lengthOfMonth());

            int expectedMinutes = HoursPayPolicy.expectedMinutes(
                    start, end, true, HOLIDAYS_2027);
            int paidMinutes = HoursPayPolicy.expectedPaidMinutes(
                    start, end, true, HOLIDAYS_2027);

            assertEquals(GORLE_DAYS[month - 1] * 540, expectedMinutes,
                    "Gorle expected minutes for month " + month);
            assertEquals(GORLE_DAYS[month - 1] * 9 * 60, paidMinutes,
                    "Gorle paid minutes for month " + month);
        }
    }

    @Test
    void cyond2027HolidaysAlsoApplyToGorle() {
        List<CompanyHoliday> holidays = HOLIDAYS_2027.stream()
                .sorted()
                .map(date -> {
                    CompanyHoliday holiday = new CompanyHoliday();
                    holiday.setHolidayDate(date);
                    holiday.setName("2027 Holiday");
                    holiday.setCompanyCode("CYOND");
                    return holiday;
                })
                .toList();

        CompanyHolidayCalendar calendar = new CompanyHolidayCalendar(null);

        assertEquals(HOLIDAYS_2027, calendar.forCompany(holidays, "GORLE"));
    }

    @Test
    void casualAndPaidLeaveAreNotDeducted() {
        int day = HoursPayPolicy.PAID_WORK_MINUTES;
        int expected = 10 * day;
        int worked = expected - 2 * day;
        assertEquals(0, HoursPayPolicy.deductibleShortfall(expected, worked));
        assertEquals(
                day,
                HoursPayPolicy.deductibleShortfall(expected, expected - 3 * day));
    }
}
