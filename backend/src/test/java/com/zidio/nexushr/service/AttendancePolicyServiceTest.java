package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.repository.AttendanceAuditRepository;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.AttendanceSelfieRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttendancePolicyServiceTest {

    @Mock
    private AttendanceRepository attendanceRepository;

    @Mock
    private AttendanceAuditRepository auditRepository;

    @Mock
    private AttendanceSelfieRepository selfieRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @InjectMocks
    private AttendancePolicyService attendancePolicyService;

    @Test
    void manualOpenDayUsesOnlyConfirmedTimeAfterHeartbeatTimeout() {
        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        Employee employee = new Employee();
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setAttendanceDate(now.toLocalDate());
        record.setCheckInTime(now.minusHours(5));
        record.setSessionStartedAt(now.minusHours(2));
        record.setLastActivityAt(now.minusHours(1));
        record.setClosedWorkMinutes(180);
        record.setManualLunch(true);

        assertThat(record.getWorkMinutes()).isEqualTo(240);
        assertThat(AttendanceRules.payrollMinutes(record, now)).isEqualTo(240);
    }

    @Test
    void lunchDoesNotExpireForMissingHeartbeats() {
        Employee employee = new Employee();
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setCheckInTime(LocalDateTime.of(2026, 11, 25, 9, 0));
        record.setLunchStartedAt(LocalDateTime.of(2026, 11, 25, 13, 0));
        record.setClosedWorkMinutes(240);
        record.setManualLunch(true);

        assertThat(attendancePolicyService.closeIfHeartbeatExpired(
                record, LocalDateTime.of(2026, 11, 25, 14, 30))).isFalse();
        assertThat(record.getWorkMinutes()).isEqualTo(240);
    }

    @Test
    void lateHeartbeatClosesInsteadOfExtendingTheSession() {
        Employee employee = new Employee();
        employee.setId(8L);
        LocalDateTime lastHeartbeat =
                LocalDateTime.now(AttendanceService.COMPANY_ZONE).minusMinutes(35);

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setAttendanceDate(lastHeartbeat.toLocalDate());
        record.setCheckInTime(lastHeartbeat.minusHours(1));
        record.setSessionStartedAt(record.getCheckInTime());
        record.setLastActivityAt(lastHeartbeat);

        when(attendanceRepository.lockByEmployeeAndDate(
                8L, LocalDate.now(AttendanceService.COMPANY_ZONE)))
                .thenReturn(Optional.of(record));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());
        when(attendanceRepository.save(record)).thenReturn(record);

        attendancePolicyService.heartbeat(8L);

        assertThat(record.getCheckOutTime()).isEqualTo(lastHeartbeat);
        assertThat(record.getLastActivityAt()).isEqualTo(lastHeartbeat);
        assertThat(record.getWorkMinutes()).isEqualTo(60);
    }

    @Test
    void heartbeatExpiryUsesExactThirtyMinuteThresholdAndLastHeartbeat() {
        Employee employee = new Employee();
        employee.setId(8L);

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setAttendanceDate(LocalDate.of(2026, 11, 25));
        record.setCheckInTime(LocalDateTime.of(2026, 11, 25, 9, 0));
        record.setSessionStartedAt(record.getCheckInTime());
        record.setLastActivityAt(record.getCheckInTime().plusHours(2));

        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());

        assertThat(attendancePolicyService.closeIfHeartbeatExpired(
                record, record.getLastActivityAt().plusMinutes(30).minusNanos(1))).isFalse();
        assertThat(attendancePolicyService.closeIfHeartbeatExpired(
                record, record.getLastActivityAt().plusMinutes(30))).isFalse();
        assertThat(attendancePolicyService.closeIfHeartbeatExpired(
                record, record.getLastActivityAt().plusMinutes(31))).isTrue();

        assertThat(record.getCheckOutTime())
                .isEqualTo(LocalDateTime.of(2026, 11, 25, 11, 0));
        assertThat(record.getWorkMinutes()).isEqualTo(120);
        assertThat(attendancePolicyService.closeIfHeartbeatExpired(
                record, LocalDateTime.of(2026, 11, 25, 12, 0))).isFalse();
    }

    @Test
    void heartbeatExpiryDoesNotApplyToSiteWorkers() {
        Employee employee = new Employee();
        employee.setSiteVisitor(true);

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setCheckInTime(LocalDateTime.of(2026, 11, 25, 9, 0));

        assertThat(attendancePolicyService.closeIfHeartbeatExpired(
                record, LocalDateTime.of(2026, 11, 25, 18, 0))).isFalse();
        assertThat(record.getCheckOutTime()).isNull();
    }

    @Test
    void automaticLogoutClosesTheOpenDayNineHoursAfterCheckIn() {
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setFullName("Site Staff");

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setAttendanceDate(LocalDate.of(2026, 10, 22));
        record.setCheckInTime(LocalDateTime.of(2026, 10, 22, 9, 30));
        record.setSessionStartedAt(record.getCheckInTime());
        record.setAttendanceStatus("OPEN");
        record.setClosedWorkMinutes(0);
        record.setBreakMinutes(0);

        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());

        attendancePolicyService.automaticLogout(record);

        assertThat(record.getCheckOutTime())
                .isEqualTo(LocalDateTime.of(2026, 10, 22, 18, 30));
        assertThat(record.getBlueFlag()).isTrue();
        assertThat(record.getAttendanceStatus()).isEqualTo("CLOSED");
        assertThat(record.getWorkMinutes()).isEqualTo(540);
        verify(auditRepository).save(any());
    }

    @Test
    void checkOutKeepsClockedHoursWhenChromeWasIdle() {
        Employee employee = new Employee();
        employee.setId(4L);
        employee.setFullName("Yakub");

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setAttendanceDate(LocalDate.of(2026, 10, 26));
        record.setCheckInTime(LocalDateTime.of(2026, 10, 26, 11, 30, 44));
        record.setCheckOutTime(LocalDateTime.of(2026, 10, 26, 17, 52, 46));
        record.setClosedWorkMinutes(337);
        record.setWorkMinutes(337);
        record.setBreakMinutes(0);
        record.setSessionIdleMinutes(270);
        record.setLastActivityAt(LocalDateTime.of(2026, 10, 26, 12, 0));

        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());

        attendancePolicyService.onCheckOut(record, employee);

        assertThat(record.getWorkMinutes()).isEqualTo(337);
        assertThat(record.getClosedWorkMinutes()).isEqualTo(337);
        assertThat(record.getYellowFlag()).isNotEqualTo(true);
    }

    @Test
    void heartbeatChecksOutWhenTheDesktopIsIdleMoreThanThirtyMinutes() {
        Employee employee = new Employee();
        employee.setId(4L);
        employee.setFullName("Yakub");

        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        LocalDateTime lastActivity = now.minusMinutes(40);

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(employee);
        record.setAttendanceDate(now.toLocalDate());
        record.setCheckInTime(now.minusHours(3));
        record.setSessionStartedAt(record.getCheckInTime());
        record.setLastActivityAt(lastActivity);
        record.setAttendanceStatus("OPEN");
        record.setClosedWorkMinutes(0);
        record.setBreakMinutes(0);

        when(attendanceRepository.lockByEmployeeAndDate(4L, now.toLocalDate()))
                .thenReturn(Optional.of(record));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());
        when(attendanceRepository.save(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        attendancePolicyService.heartbeat(4L);

        assertThat(record.getCheckOutTime()).isEqualTo(lastActivity);
        assertThat(record.getAttendanceStatus()).isEqualTo("IDLE");
        assertThat(record.getSessionStartedAt()).isNull();
        assertThat(record.getYellowFlag()).isTrue();
        assertThat(record.getClosedWorkMinutes()).isEqualTo(
                AttendanceRules.sessionMinutes(now.minusHours(3), lastActivity));
    }

    @Test
    void monthlyPenaltiesRepeatForEveryCompleteGroupOfThreeFlags() {
        Employee employee = new Employee();
        employee.setId(99L);

        List<AttendanceRecord> records = new java.util.ArrayList<>();

        for (int i = 1; i <= 6; i++) {
            AttendanceRecord record = new AttendanceRecord();
            record.setId((long) i);
            record.setEmployee(employee);
            record.setAttendanceDate(LocalDate.of(2026, 11, i));
            record.setLateWarning(true);
            record.setYellowFlag(true);
            record.setRedFlag(true);
            records.add(record);
        }

        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(99L), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(records);

        attendancePolicyService.applyMonthPenalties(records.get(5));

        // Third flag in each category receives the first penalty.
        assertThat(records.get(2).getDeductedMinutes()).isEqualTo(600);

        // Sixth flag in each category receives the second penalty.
        assertThat(records.get(5).getDeductedMinutes()).isEqualTo(600);

        assertThat(records.get(2).getPenaltyNote())
                .contains("Every 3 late arrivals")
                .contains("Every 3 yellow inactivity flags")
                .contains("Every 3 red lunch-return flags");

        // Recalculation must rebuild allocations, not duplicate them.
        attendancePolicyService.applyMonthPenalties(records.get(5));

        assertThat(records.get(2).getDeductedMinutes()).isEqualTo(600);
        assertThat(records.get(5).getDeductedMinutes()).isEqualTo(600);

        verify(attendanceRepository, org.mockito.Mockito.times(2)).saveAll(any());
    }}
