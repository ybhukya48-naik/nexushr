package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.NotificationType;
import com.zidio.nexushr.repository.AttendanceAuditRepository;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.AttendanceSelfieRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttendanceInactivityServiceTest {

    @Mock
    private AttendanceRepository attendanceRepository;

    @Mock
    private AttendanceAuditRepository auditRepository;

    @Mock
    private AttendanceSelfieRepository selfieRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationService notificationService;

    @Test
    void closeExpiredOpenSessions_logsOutAtLastHeartbeat() {
        Employee employee = new Employee();
        employee.setId(7L);
        employee.setFullName("Bhukya Yakub");

        LocalDate yesterday = LocalDate.now(AttendanceService.COMPANY_ZONE).minusDays(1);
        AttendanceRecord missed = new AttendanceRecord();
        missed.setId(1L);
        missed.setEmployee(employee);
        missed.setAttendanceDate(yesterday);
        missed.setCheckInTime(yesterday.atTime(10, 15, 21));
        missed.setSessionStartedAt(missed.getCheckInTime());
        missed.setLastActivityAt(missed.getCheckInTime().plusHours(4));
        missed.setAttendanceStatus("OPEN");
        missed.setClosedWorkMinutes(0);
        missed.setBreakMinutes(0);
        missed.setLateWarning(true);

        LocalDate tomorrow = LocalDate.now(AttendanceService.COMPANY_ZONE).plusDays(1);
        AttendanceRecord stillWorking = new AttendanceRecord();
        stillWorking.setId(2L);
        stillWorking.setEmployee(employee);
        stillWorking.setAttendanceDate(tomorrow);
        stillWorking.setCheckInTime(tomorrow.atTime(10, 15));
        stillWorking.setSessionStartedAt(stillWorking.getCheckInTime());
        stillWorking.setAttendanceStatus("OPEN");
        stillWorking.setClosedWorkMinutes(0);
        stillWorking.setBreakMinutes(0);

        when(attendanceRepository.findOpenRecordIds()).thenReturn(List.of(1L, 2L));
        when(attendanceRepository.lockById(1L)).thenReturn(Optional.of(missed));
        when(attendanceRepository.lockById(2L)).thenReturn(Optional.of(stillWorking));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());
        when(notificationRepository.existsByEmployeeIdAndNotificationTypeAndMessageContaining(
                any(), any(NotificationType.class), any())).thenReturn(true);

        AttendancePolicyService policy = new AttendancePolicyService(
                attendanceRepository, auditRepository, selfieRepository, employeeRepository);
        AttendanceInactivityService service = new AttendanceInactivityService(
                employeeRepository,
                attendanceRepository,
                notificationRepository,
                notificationService,
                policy);

        service.closeExpiredOpenSessions();

        assertThat(missed.getCheckOutTime()).isEqualTo(yesterday.atTime(10, 15, 21).plusHours(4));
        assertThat(missed.getBlueFlag()).isTrue();
        assertThat(missed.getAttendanceStatus()).isEqualTo("CLOSED");
        assertThat(missed.getWorkMinutes()).isEqualTo(
                AttendanceRules.payableWorkMinutes(
                        AttendanceRules.sessionMinutes(
                                yesterday.atTime(10, 15, 21),
                                yesterday.atTime(10, 15, 21).plusHours(4)),
                        0));
        assertThat(stillWorking.getCheckOutTime()).isNull();
    }

    @Test
    void closeExpiredOpenSessions_appliesScheduledLogoutDeadline() {
        Employee employee = new Employee();
        employee.setId(8L);
        employee.setFullName("Test Employee");

        LocalDate date = LocalDate.of(2026, 12, 2);
        LocalDateTime checkIn = date.atTime(10, 0);
        LocalDateTime schedulerTime = date.plusDays(1).atTime(19, 1);
        LocalDateTime lastActivity = schedulerTime.minusMinutes(5);

        AttendanceRecord record = new AttendanceRecord();
        record.setId(3L);
        record.setEmployee(employee);
        record.setAttendanceDate(date);
        record.setCheckInTime(checkIn);
        record.setSessionStartedAt(lastActivity);
        record.setLastActivityAt(lastActivity);
        record.setAttendanceStatus("OPEN");
        record.setClosedWorkMinutes(475);
        record.setBreakMinutes(0);

        when(attendanceRepository.findOpenRecordIds()).thenReturn(List.of(3L));
        when(attendanceRepository.lockById(3L)).thenReturn(Optional.of(record));

        when(notificationRepository.existsByEmployeeIdAndNotificationTypeAndMessageContaining(
                any(), any(NotificationType.class), any())).thenReturn(true);

        AttendancePolicyService policy = new AttendancePolicyService(
                attendanceRepository, auditRepository, selfieRepository, employeeRepository);
        AttendanceInactivityService service = new AttendanceInactivityService(
                employeeRepository,
                attendanceRepository,
                notificationRepository,
                notificationService,
                policy);

        service.closeExpiredOpenSessions(schedulerTime);

        assertThat(record.getCheckOutTime()).isEqualTo(date.atTime(19, 0));
        assertThat(record.getAttendanceStatus()).isEqualTo("CLOSED");
        assertThat(record.getWorkMinutes()).isEqualTo(AttendanceRules.WORK_MINUTES);
        assertThat(record.getOvertimeMinutes()).isZero();
    }

    @Test
    void closeExpiredOpenSessions_doesNotAutomaticallyCheckoutAfterEightActiveHours() {
        Employee employee = new Employee();
        employee.setId(9L);
        employee.setFullName("Target Test Employee");

        LocalDate date = LocalDate.now(AttendanceService.COMPANY_ZONE);
        LocalDateTime schedulerTime = date.atTime(20, 0);

        AttendanceRecord record = new AttendanceRecord();
        record.setId(10L);
        record.setEmployee(employee);
        record.setAttendanceDate(date);
        record.setCheckInTime(date.atTime(9, 30));
        record.setSessionStartedAt(schedulerTime.minusMinutes(10));
        record.setLastActivityAt(schedulerTime.minusMinutes(5));
        record.setAttendanceStatus("OPEN");
        record.setClosedWorkMinutes(475);
        record.setBreakMinutes(0);
        record.setManualLunch(true);

        when(attendanceRepository.findOpenRecordIds()).thenReturn(List.of(10L));
        when(attendanceRepository.lockById(10L)).thenReturn(Optional.of(record));

        AttendancePolicyService policy = new AttendancePolicyService(
                attendanceRepository, auditRepository, selfieRepository, employeeRepository);
        AttendanceInactivityService service = new AttendanceInactivityService(
                employeeRepository, attendanceRepository, notificationRepository, notificationService, policy);

        service.closeExpiredOpenSessions(schedulerTime);

        assertThat(record.getCheckOutTime()).isNull();
        assertThat(record.getAttendanceStatus()).isEqualTo("OPEN");
        assertThat(record.getBlueFlag()).isNotEqualTo(true);
    }
    @Test
    void closeExpiredOpenSessions_doesNotForceCheckoutBeforeEightActiveHours() {
        Employee employee = new Employee();
        employee.setId(11L);
        employee.setFullName("Incomplete Work Test");

        LocalDate date = LocalDate.now(AttendanceService.COMPANY_ZONE);
        LocalDateTime schedulerTime = date.atTime(20, 0);

        AttendanceRecord record = new AttendanceRecord();
        record.setId(12L);
        record.setEmployee(employee);
        record.setAttendanceDate(date);
        record.setCheckInTime(date.atTime(9, 30));
        record.setSessionStartedAt(schedulerTime.minusHours(1));
        record.setLastActivityAt(schedulerTime.minusMinutes(5));
        record.setAttendanceStatus("OPEN");
        record.setClosedWorkMinutes(300);
        record.setBreakMinutes(0);
        record.setManualLunch(true);

        when(attendanceRepository.findOpenRecordIds()).thenReturn(List.of(12L));
        when(attendanceRepository.lockById(12L)).thenReturn(Optional.of(record));

        AttendancePolicyService policy = new AttendancePolicyService(
                attendanceRepository, auditRepository, selfieRepository, employeeRepository);
        AttendanceInactivityService service = new AttendanceInactivityService(
                employeeRepository, attendanceRepository, notificationRepository, notificationService, policy);

        service.closeExpiredOpenSessions(schedulerTime);

        assertThat(record.getCheckOutTime()).isNull();
        assertThat(record.getAttendanceStatus()).isEqualTo("OPEN");
    }

    @Test
    void closeExpiredOpenSessions_doesNotCheckoutWhileEmployeeIsOnLunch() {
        Employee employee = new Employee();
        employee.setId(13L);
        employee.setFullName("Lunch Test Employee");

        LocalDate date = LocalDate.now(AttendanceService.COMPANY_ZONE);
        LocalDateTime schedulerTime = date.atTime(20, 0);

        AttendanceRecord record = new AttendanceRecord();
        record.setId(14L);
        record.setEmployee(employee);
        record.setAttendanceDate(date);
        record.setCheckInTime(date.atTime(9, 30));
        record.setLunchStartedAt(schedulerTime.minusMinutes(30));
        record.setLastActivityAt(schedulerTime.minusMinutes(30));
        record.setAttendanceStatus("OPEN");
        record.setClosedWorkMinutes(300);
        record.setBreakMinutes(0);
        record.setManualLunch(true);

        when(attendanceRepository.findOpenRecordIds()).thenReturn(List.of(14L));
        when(attendanceRepository.lockById(14L)).thenReturn(Optional.of(record));

        AttendancePolicyService policy = new AttendancePolicyService(
                attendanceRepository, auditRepository, selfieRepository, employeeRepository);
        AttendanceInactivityService service = new AttendanceInactivityService(
                employeeRepository, attendanceRepository, notificationRepository, notificationService, policy);

        service.closeExpiredOpenSessions(schedulerTime);

        assertThat(record.getCheckOutTime()).isNull();
        assertThat(record.getAttendanceStatus()).isEqualTo("OPEN");
    }
    @Test
    void alertChromeInactive_checksOutWhenTheDesktopIsIdleMoreThanThirtyMinutes() {
        Employee employee = new Employee();
        employee.setId(7L);
        employee.setFullName("Bhukya Yakub");

        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        LocalDateTime lastActivity = now.minusMinutes(45);

        AttendanceRecord idle = new AttendanceRecord();
        idle.setId(3L);
        idle.setEmployee(employee);
        idle.setAttendanceDate(now.toLocalDate());
        idle.setCheckInTime(now.minusHours(2));
        idle.setSessionStartedAt(idle.getCheckInTime());
        idle.setLastActivityAt(lastActivity);
        idle.setAttendanceStatus("OPEN");
        idle.setClosedWorkMinutes(0);
        idle.setBreakMinutes(0);

        AttendanceRecord active = new AttendanceRecord();
        active.setId(4L);
        active.setEmployee(employee);
        active.setAttendanceDate(now.toLocalDate());
        active.setCheckInTime(now.minusHours(1));
        active.setSessionStartedAt(active.getCheckInTime());
        active.setLastActivityAt(now.minusMinutes(5));
        active.setAttendanceStatus("OPEN");
        active.setClosedWorkMinutes(0);
        active.setBreakMinutes(0);

        when(attendanceRepository.findByAttendanceDate(now.toLocalDate()))
                .thenReturn(List.of(idle, active));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(any(), any(), any()))
                .thenReturn(List.of());
        when(notificationRepository.existsByEmployeeIdAndNotificationTypeAndMessageContaining(
                any(), any(NotificationType.class), any())).thenReturn(true);

        AttendancePolicyService policy = new AttendancePolicyService(
                attendanceRepository, auditRepository, selfieRepository, employeeRepository);
        AttendanceInactivityService service = new AttendanceInactivityService(
                employeeRepository,
                attendanceRepository,
                notificationRepository,
                notificationService,
                policy);

        service.alertChromeInactive();

        assertThat(idle.getCheckOutTime()).isEqualTo(lastActivity);
        assertThat(idle.getAttendanceStatus()).isEqualTo("IDLE");
        assertThat(active.getCheckOutTime()).isNull();
    }
}
