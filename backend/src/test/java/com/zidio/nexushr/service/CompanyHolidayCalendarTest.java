package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.CompanyHoliday;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanyHolidayCalendarTest {

    private CompanyHoliday holiday(String companyCode, LocalDate date) {
        CompanyHoliday holiday = new CompanyHoliday();
        holiday.setCompanyCode(companyCode);
        holiday.setHolidayDate(date);
        holiday.setName("Test Holiday");
        return holiday;
    }

    @Test
    void cyond2027HolidayAlsoAppliesToGorleAndGgea() {
        CompanyHoliday holiday = holiday("CYOND", LocalDate.of(2027, 1, 1));

        assertTrue(CompanyHolidayCalendar.appliesToCompany(holiday, "GORLE"));
        assertTrue(CompanyHolidayCalendar.appliesToCompany(holiday, "GGEA"));
    }

    @Test
    void cyondHolidayOutside2027DoesNotApplyToGorle() {
        CompanyHoliday holiday = holiday("CYOND", LocalDate.of(2026, 1, 1));

        assertFalse(CompanyHolidayCalendar.appliesToCompany(holiday, "GORLE"));
    }

    @Test
    void cyond2027HolidayDoesNotApplyToUnrelatedCompany() {
        CompanyHoliday holiday = holiday("CYOND", LocalDate.of(2027, 1, 1));

        assertFalse(CompanyHolidayCalendar.appliesToCompany(holiday, "OTHER"));
    }

    @Test
    void globalHolidayAppliesToEveryCompany() {
        CompanyHoliday nullCode = holiday(null, LocalDate.of(2027, 1, 1));
        CompanyHoliday blankCode = holiday(" ", LocalDate.of(2027, 1, 1));

        assertTrue(CompanyHolidayCalendar.appliesToCompany(nullCode, "GORLE"));
        assertTrue(CompanyHolidayCalendar.appliesToCompany(blankCode, "CYOND"));
    }
}
