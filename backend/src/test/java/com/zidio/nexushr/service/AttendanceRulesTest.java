package com.zidio.nexushr.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttendanceRulesTest {

    @Test
    void bufferUntilTenFifteenIsNotLate() {
        assertFalse(AttendanceRules.isLateArrival(LocalTime.of(9, 30)));
        assertFalse(AttendanceRules.isLateArrival(LocalTime.of(10, 15)));
        assertTrue(AttendanceRules.isLateArrival(LocalTime.of(10, 16)));
        assertEquals(46, AttendanceRules.lateArrivalMinutes(LocalTime.of(10, 16)));
    }

    @Test
    void lunchIsRemovedFromWorkAndALaterCheckInResumes() {
        LocalDateTime in = LocalDateTime.of(2026, 10, 22, 9, 30);
        LocalDateTime lunchOut = LocalDateTime.of(2026, 10, 22, 13, 0);
        LocalDateTime back = LocalDateTime.of(2026, 10, 22, 13, 45);
        LocalDateTime out = LocalDateTime.of(2026, 10, 22, 18, 15);

        AttendanceDay day = new AttendanceDay();
        day.checkIn(in);
        day.checkOut(lunchOut);
        day.checkIn(back);
        day.checkOut(out);

        assertEquals(AttendanceRules.WORK_MINUTES, day.closedWorkMinutes());
        assertEquals(45, day.breakMinutes());
        assertEquals(525, AttendanceRules.payableWorkMinutes(day.closedWorkMinutes(), 45, true));
    }

    @Test
    void morningHoursKeepTheFullTimeSinceCheckIn() {
        LocalDateTime in = LocalDateTime.of(2026, 10, 27, 10, 4);
        LocalDateTime noon = in.plusHours(2).plusMinutes(8);
        assertEquals(128, AttendanceRules.workedMinutes(in, noon));
    }

    @Test
    void nineHourStayIsEightHoursOfWork() {
        LocalDateTime in = LocalDateTime.of(2026, 10, 22, 9, 30);
        LocalDateTime out = in.plusHours(9);
        assertEquals(AttendanceRules.PRESENCE_MINUTES, AttendanceRules.workedMinutes(in, out));
    }

    @Test
    void lunchTakenAtMiddayStillLeavesEightHours() {
        AttendanceDay day = new AttendanceDay();
        LocalDateTime in = LocalDateTime.of(2026, 10, 22, 9, 30);
        day.checkIn(in);
        day.checkOut(in.plusHours(3));
        day.checkIn(in.plusHours(4));
        day.checkOut(in.plusHours(9));

        assertEquals(60, day.breakMinutes());
        assertEquals(AttendanceRules.PRESENCE_MINUTES,
                AttendanceRules.payableWorkMinutes(day.closedWorkMinutes(), 60, true));
    }

    @Test
    void unusedLunchCreditRequiresCompletedLunch() {
        assertEquals(480, AttendanceRules.payableWorkMinutes(480, 0, false));
        assertEquals(480, AttendanceRules.payableWorkMinutes(480, 15, false));
        assertEquals(495, AttendanceRules.payableWorkMinutes(480, 15, true));
        assertEquals(510, AttendanceRules.payableWorkMinutes(480, 30, true));
        assertEquals(525, AttendanceRules.payableWorkMinutes(480, 45, true));
        assertEquals(540, AttendanceRules.payableWorkMinutes(480, 60, true));
        assertEquals(240, AttendanceRules.payableWorkMinutes(240, 0, false));
    }

    @Test
    void twoArgumentCalculationDoesNotGrantLunchCredit() {
        assertEquals(480, AttendanceRules.payableWorkMinutes(480, 0));
        assertEquals(480, AttendanceRules.payableWorkMinutes(480, 30));
        assertEquals(480, AttendanceRules.payableWorkMinutes(480, 45));
        assertEquals(480, AttendanceRules.payableWorkMinutes(480, 60));
        assertEquals(240, AttendanceRules.payableWorkMinutes(240, 0));
        assertEquals(540, AttendanceRules.payableWorkMinutes(600, 0));
    }
    @Test
    void sundaysAndRepublicDayAreNotWorkingDays() {
        assertFalse(AttendanceRules.isWorkingDay(LocalDate.of(2026, 10, 25), false));
        assertFalse(AttendanceRules.isWorkingDay(LocalDate.of(2026, 1, 26), false));
        assertTrue(AttendanceRules.isWorkingDay(LocalDate.of(2026, 10, 22), false));
    }
    @Test
    void automaticLogoutUsesNineHoursOr1930WhicheverComesFirst() {
        assertEquals(
                LocalDateTime.of(2026, 10, 22, 18, 30),
                AttendanceRules.automaticLogoutAt(
                        LocalDateTime.of(2026, 10, 22, 9, 30)));

        assertEquals(
                LocalDateTime.of(2026, 10, 22, 19, 15),
                AttendanceRules.automaticLogoutAt(
                        LocalDateTime.of(2026, 10, 22, 10, 15)));

        assertEquals(
                LocalDateTime.of(2026, 10, 22, 19, 30),
                AttendanceRules.automaticLogoutAt(
                        LocalDateTime.of(2026, 10, 22, 10, 30)));

        assertEquals(
                LocalDateTime.of(2026, 10, 22, 19, 30),
                AttendanceRules.automaticLogoutAt(
                        LocalDateTime.of(2026, 10, 22, 11, 30)));
    }
}