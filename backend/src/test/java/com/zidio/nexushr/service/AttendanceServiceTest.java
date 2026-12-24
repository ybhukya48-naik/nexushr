package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.PayrollRecord;
import com.zidio.nexushr.domain.PayrollStatus;
import com.zidio.nexushr.domain.LeaveRequest;
import com.zidio.nexushr.domain.LeaveStatus;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.PayrollRepository;
import com.zidio.nexushr.repository.LeaveRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AttendanceServiceTest {

    @Mock
    private AttendanceRepository attendanceRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private PayrollRepository payrollRepository;

    @Mock
    private LeaveRequestRepository leaveRequestRepository;

    @InjectMocks
    private AttendanceService attendanceService;

    private AttendanceRecord record;
    private Employee employee;

    private final LocalDate date =
            LocalDate.of(2026, 7, 1);

    @BeforeEach
    void setUp() {

        employee = new Employee();
        employee.setId(100L);
        employee.setEmail("employee@example.com");
        employee.setEmployeeCode("EMP100");

        record = new AttendanceRecord();
        record.setId(1L);
        record.setEmployee(employee);
        record.setAttendanceDate(date);

        record.setCheckInTime(
                LocalDateTime.of(2026, 7, 1, 9, 0)
        );

        record.setCheckOutTime(
                LocalDateTime.of(2026, 7, 1, 17, 0)
        );

        record.setWorkMinutes(480);
    }

    @Test
    void checkoutRequiresManuallyEndingLunch() {
        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        AttendanceRecord today = new AttendanceRecord();
        today.setEmployee(employee);
        today.setAttendanceDate(now.toLocalDate());
        today.setCheckInTime(now.minusHours(1));
        today.setManualLunch(true);
        today.setLunchStartedAt(now.minusMinutes(15));
        when(employeeRepository.findById(100L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.lockByEmployeeAndDate(100L, now.toLocalDate())).thenReturn(Optional.of(today));
        assertThatThrownBy(() -> attendanceService.checkOut(100L)).hasMessageContaining("End lunch before checking out");
        assertThat(today.getLunchStartedAt()).isNotNull();
        assertThat(today.getCheckOutTime()).isNull();
        verify(attendanceRepository, never()).save(any());
    }

    @Test
    void manualLunchPausesWorkAndCheckoutDoesNotStartLunch() {
        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        AttendanceRecord today = new AttendanceRecord();
        today.setEmployee(employee);
        today.setAttendanceDate(now.toLocalDate());
        today.setCheckInTime(now.minusHours(2));
        today.setSessionStartedAt(now.minusHours(2));
        today.setManualLunch(true);
        when(employeeRepository.findById(100L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.lockByEmployeeAndDate(100L, now.toLocalDate())).thenReturn(Optional.of(today));
        when(attendanceRepository.save(today)).thenReturn(today);

        attendanceService.lunch(100L, true);
        assertThat(today.getCheckOutTime()).isNull();
        assertThat(today.getLunchStartedAt()).isNotNull();
        assertThat(today.getWorkMinutes()).isBetween(120, 121);
        assertThatThrownBy(() -> attendanceService.lunch(100L, true))
                .hasMessageContaining("already started");

        attendanceService.lunch(100L, false);
        assertThat(today.isLunchTaken()).isTrue();
        assertThat(today.getLunchStartedAt()).isNull();
        assertThat(today.getSessionStartedAt()).isNotNull();
        attendanceService.checkOut(100L);
        assertThat(today.getLunchStartedAt()).isNull();
        assertThat(today.getCheckOutTime()).isNotNull();
        assertThat(today.getWorkMinutes()).isBetween(120, 121);
    }

    @Test

    void liveManualAttendanceWorkMinutesAreCappedAtNineHours() {

        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);

        AttendanceRecord record = new AttendanceRecord();

        record.setCheckInTime(now.minusHours(9));

        record.setSessionStartedAt(now.minusHours(9));

        record.setLastActivityAt(now);

        record.setClosedWorkMinutes(0);

        record.setManualLunch(true);


        assertThat(record.getWorkMinutes()).isEqualTo(540);

    }


    @Test

    void eightHoursWithoutLunchAreNotAutomaticallyReduced() {
        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        AttendanceRecord today = new AttendanceRecord();
        today.setEmployee(employee);
        today.setAttendanceDate(now.toLocalDate());
        today.setCheckInTime(now.minusHours(9));
        today.setSessionStartedAt(now.minusHours(9));
        today.setManualLunch(true);
        when(employeeRepository.findById(100L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.lockByEmployeeAndDate(100L, now.toLocalDate())).thenReturn(Optional.of(today));
        when(attendanceRepository.save(today)).thenReturn(today);

        attendanceService.checkOut(100L);
        assertThat(today.getClosedWorkMinutes()).isBetween(540, 541);
        assertThat(today.getWorkMinutes()).isEqualTo(540);
        assertThat(today.getOvertimeMinutes()).isZero();
        assertThat(AttendanceRules.payrollMinutes(today, now)).isEqualTo(540);
        assertThat(today.getLunchStartedAt()).isNull();
    }

    @Test
    void extendedLunchDoesNotAddUnattendedMinutesToWorkingHours() {
        employee.setId(100L);
        AttendanceRecord lunch = new AttendanceRecord();
        lunch.setEmployee(employee);
        lunch.setAttendanceDate(LocalDate.now(AttendanceService.COMPANY_ZONE));
        lunch.setCheckInTime(LocalDateTime.now(AttendanceService.COMPANY_ZONE).minusHours(5));
        lunch.setSessionStartedAt(null);
        lunch.setLunchStartedAt(LocalDateTime.now(AttendanceService.COMPANY_ZONE).minusHours(3));
        lunch.setClosedWorkMinutes(120);
        lunch.setWorkMinutes(120);
        lunch.setBreakMinutes(0);
        lunch.setManualLunch(true);
        when(employeeRepository.findById(100L)).thenReturn(java.util.Optional.of(employee));
        when(attendanceRepository.lockByEmployeeAndDate(eq(100L), any(LocalDate.class)))
                .thenReturn(java.util.Optional.of(lunch));
        when(attendanceRepository.save(lunch)).thenReturn(lunch);

        AttendanceRecord result = attendanceService.lunch(100L, false);

        assertThat(result.getClosedWorkMinutes()).isEqualTo(120);
        assertThat(result.getWorkMinutes()).isEqualTo(120);
        assertThat(result.getBreakMinutes()).isZero();
        assertThat(result.getLunchMinutes()).isEqualTo(60);
        assertThat(result.isLunchTaken()).isTrue();
        assertThat(result.getSessionStartedAt()).isNotNull();
    }

    @Test
    void generatePayroll_usesStoredAnnualCtcForNewRecords() {
        employee.setBaseSalary(new BigDecimal("50000"));
        employee.setAnnualCtc(new BigDecimal("1200000"));
        when(employeeRepository.findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus.ACTIVE))
                .thenReturn(List.of(employee));
        when(payrollRepository.findByPayMonth("2026-07")).thenReturn(List.of());
        when(attendanceRepository.findByAttendanceDateBetween(any(), any())).thenReturn(List.of(record));
        List<PayrollRecord> saved = new java.util.ArrayList<>();
        when(payrollRepository.saveAll(anyList())).thenAnswer(invocation -> {
            List<PayrollRecord> batch = invocation.getArgument(0);
            saved.addAll(batch);
            return batch;
        });
        attendanceService.generatePayrollFromAttendance("2026-07", "");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getCtc()).isEqualByComparingTo("1200000");
        assertThat(saved.get(0).getEarnedGross()).isEqualByComparingTo("3292.18");
        assertThat(saved.get(0).getCasualLeave()).isEqualByComparingTo("0");
    }

    @Test
    void sampleWorkbookShowsMonthlyCtcFromAnnualCtc() throws IOException {
        employee.setBaseSalary(new BigDecimal("50000"));
        employee.setAnnualCtc(new BigDecimal("288000"));
        when(employeeRepository.findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus.ACTIVE))
                .thenReturn(List.of(employee));

        try (XSSFWorkbook workbook = new XSSFWorkbook(
                new ByteArrayInputStream(attendanceService.sampleAttendanceWorkbook()))) {
            assertThat(workbook.getSheetAt(0).getRow(0).getCell(4).getStringCellValue())
                    .isEqualTo("Monthly CTC");
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(4).getStringCellValue())
                    .isEqualTo("24000.00");
        }
    }

    @Test
    void sampleWorkbookFallbackValuesAreMonthly() throws IOException {
        when(employeeRepository.findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus.ACTIVE))
                .thenReturn(List.of());

        try (XSSFWorkbook workbook = new XSSFWorkbook(
                new ByteArrayInputStream(attendanceService.sampleAttendanceWorkbook()))) {
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(4).getStringCellValue())
                    .isEqualTo("60000");
        }
    }

    @Test
    void generatePayroll_reportsZeroWhenEmployeeHasNoSalary() {
        employee.setBaseSalary(BigDecimal.ZERO);
        employee.setAnnualCtc(null);
        when(employeeRepository.findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus.ACTIVE))
                .thenReturn(List.of(employee));
        when(payrollRepository.findByPayMonth("2026-07")).thenReturn(List.of());
        when(attendanceRepository.findByAttendanceDateBetween(any(), any())).thenReturn(List.of(record));

        int saved = attendanceService.generatePayrollFromAttendance("2026-07", "");

        assertThat(saved).isZero();
        verify(payrollRepository, never()).saveAll(anyList());
    }

    @Test
    void generatePayroll_creditsApprovedHalfDayCasualLeave() {
        employee.setAnnualCtc(new BigDecimal("288000"));
        LeaveRequest leave = new LeaveRequest();
        leave.setStartDate(LocalDate.of(2026, 7, 2));
        leave.setEndDate(leave.getStartDate());
        leave.setLeaveType("CASUAL");
        leave.setHalfDay(true);
        leave.setStatus(LeaveStatus.APPROVED);
        when(employeeRepository.findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus.ACTIVE))
                .thenReturn(List.of(employee));
        when(leaveRequestRepository.findByEmployee_IdAndStatus(100L, LeaveStatus.APPROVED))
                .thenReturn(List.of(leave));
        List<PayrollRecord> saved = new java.util.ArrayList<>();
        when(payrollRepository.saveAll(anyList())).thenAnswer(invocation -> {
            List<PayrollRecord> batch = invocation.getArgument(0);
            saved.addAll(batch);
            return batch;
        });
        attendanceService.generatePayrollFromAttendance("2026-07", "");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getWorkedMinutes()).isZero();
        assertThat(saved.get(0).getEarnedGross()).isEqualByComparingTo("444.44");
        assertThat(saved.get(0).getCasualLeave()).isEqualByComparingTo("0.5");
    }

    @Test
    void generatePayroll_preservesAnnualCtcAndDoesNotChangePaidRecords() {
        employee.setBaseSalary(new BigDecimal("1200000"));
        PayrollRecord payroll = new PayrollRecord();
        payroll.setEmployee(employee);
        payroll.setPayMonth("2026-07");
        payroll.setCtc(new BigDecimal("1200000"));
        payroll.setStatus(PayrollStatus.GENERATED);
        when(employeeRepository.findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus.ACTIVE))
                .thenReturn(List.of(employee));
        when(payrollRepository.findByPayMonth("2026-07")).thenReturn(List.of(payroll));
        when(attendanceRepository.findByAttendanceDateBetween(any(), any())).thenReturn(List.of(record));

        attendanceService.generatePayrollFromAttendance("2026-07", "");

        assertThat(payroll.getCtc()).isEqualByComparingTo("1200000");
        assertThat(payroll.getEarnedGross()).isEqualByComparingTo("3292.18");
        verify(payrollRepository).saveAll(anyList());

        reset(payrollRepository);
        payroll.setStatus(PayrollStatus.PAID);
        when(payrollRepository.findByPayMonth("2026-07")).thenReturn(List.of(payroll));
        attendanceService.generatePayrollFromAttendance("2026-07", "");
        verify(payrollRepository, never()).saveAll(anyList());
    }

    @Test
    void create_savesAndReturnsRecord() {

        when(employeeRepository.findById(100L))
                .thenReturn(Optional.of(employee));

        when(attendanceRepository
                .existsByEmployee_IdAndAttendanceDate(
                        100L,
                        date))
                .thenReturn(false);

        when(attendanceRepository.save(record))
                .thenReturn(record);

        AttendanceRecord result =
                attendanceService.create(record);

        assertThat(result)
                .isSameAs(record);

        assertThat(result.getWorkMinutes())
                .isEqualTo(480);

        record.setCheckInTime(LocalDateTime.of(2026, 10, 26, 11, 30, 44));
        record.setCheckOutTime(LocalDateTime.of(2026, 10, 26, 17, 52, 46));
        record.setWorkMinutes(67);
        record.setClosedWorkMinutes(67);
        record.setBreakMinutes(0);
        assertThat(AttendanceService.clockedMinutes(record)).isEqualTo(382);

        verify(employeeRepository)
                .findById(100L);

        verify(attendanceRepository)
                .existsByEmployee_IdAndAttendanceDate(
                        100L,
                        date);

        verify(attendanceRepository)
                .save(record);
    }

    @Test
    void checkIn_createsTodaysAttendance() {

        when(employeeRepository.findById(100L))
                .thenReturn(Optional.of(employee));

        when(attendanceRepository
                .lockByEmployeeAndDate(
                        eq(100L),
                        any(LocalDate.class)))
                .thenReturn(Optional.empty());

        AttendanceRecord savedRecord =
                new AttendanceRecord();

        savedRecord.setEmployee(employee);
        savedRecord.setAttendanceDate(LocalDate.now(AttendanceService.COMPANY_ZONE));
        savedRecord.setWorkMinutes(0);

        when(attendanceRepository.save(
                any(AttendanceRecord.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0));

        AttendanceRecord result =
                attendanceService.checkIn(100L);

        assertThat(result.getEmployee())
                .isSameAs(employee);

        assertThat(result.getAttendanceDate())
                .isEqualTo(LocalDate.now(AttendanceService.COMPANY_ZONE));

        assertThat(result.getCheckInTime())
                .isNotNull();

        assertThat(result.getCheckOutTime())
                .isNull();

        assertThat(result.getWorkMinutes())
                .isEqualTo(0);

        verify(employeeRepository)
                .findById(100L);

        verify(attendanceRepository)
                .lockByEmployeeAndDate(
                        eq(100L),
                        eq(LocalDate.now(AttendanceService.COMPANY_ZONE)));

        verify(attendanceRepository)
                .save(any(AttendanceRecord.class));
    }

    @Test
    void checkOut_updatesTodaysAttendance() {

        AttendanceRecord todayRecord =
                new AttendanceRecord();

        todayRecord.setId(10L);
        todayRecord.setEmployee(employee);
        todayRecord.setAttendanceDate(LocalDate.now(AttendanceService.COMPANY_ZONE));

        todayRecord.setCheckInTime(
                LocalDateTime.now(AttendanceService.COMPANY_ZONE).minusHours(8)
        );

        todayRecord.setCheckOutTime(null);
        todayRecord.setWorkMinutes(0);

        when(employeeRepository.findById(100L))
                .thenReturn(Optional.of(employee));

        when(attendanceRepository
                .lockByEmployeeAndDate(
                        eq(100L),
                        eq(LocalDate.now(AttendanceService.COMPANY_ZONE))))
                .thenReturn(Optional.of(todayRecord));

        when(attendanceRepository.save(todayRecord))
                .thenReturn(todayRecord);

        AttendanceRecord result =
                attendanceService.checkOut(100L);

        assertThat(result)
                .isSameAs(todayRecord);

        assertThat(result.getCheckOutTime())
                .isNotNull();

        assertThat(result.getWorkMinutes())
                .isGreaterThanOrEqualTo(0);

        verify(employeeRepository)
                .findById(100L);

        verify(attendanceRepository)
                .lockByEmployeeAndDate(
                        100L,
                        LocalDate.now(AttendanceService.COMPANY_ZONE));

        verify(attendanceRepository)
                .save(todayRecord);
    }

    @Test
    void listByEmployee_returnsSavedAttendanceAndCurrentMonthCalendarStatuses() {

        when(employeeRepository.findById(100L))
                .thenReturn(Optional.of(employee));

        when(attendanceRepository
                .findByEmployee_IdOrderByAttendanceDateDesc(100L))
                .thenReturn(List.of(record));

        List<AttendanceRecord> result =
                attendanceService.listByEmployee(100L);

        LocalDate today = LocalDate.now(AttendanceService.COMPANY_ZONE);
        LocalDate monthStart = today.withDayOfMonth(1);

        assertThat(result)
                .contains(record);

        assertThat(result)
                .anySatisfy(calendarRecord -> {
                    assertThat(calendarRecord.getId()).isNull();
                    assertThat(calendarRecord.getEmployee().getId())
                            .isEqualTo(100L);
                    assertThat(calendarRecord.getAttendanceDate())
                            .isBetween(monthStart, today);
                    assertThat(calendarRecord.getAttendanceStatus())
                            .isIn("HOLIDAY", "WEEK_OFF", "LEAVE");
                });

        verify(employeeRepository)
                .findById(100L);

        verify(attendanceRepository)
                .findByEmployee_IdOrderByAttendanceDateDesc(100L);
    }

    @Test
    void listByDate_returnsRecordsForDate() {

        when(attendanceRepository
                .findByAttendanceDate(date))
                .thenReturn(List.of(record));

        List<AttendanceRecord> result =
                attendanceService.listByDate(date);

        assertThat(result)
                .containsExactly(record);

        verify(attendanceRepository)
                .findByAttendanceDate(date);
    }

    @Test
    void listByDate_returnsEmptyList_whenNoRecordsForDate() {

        LocalDate noRecordsDate =
                LocalDate.of(2025, 1, 1);

        when(attendanceRepository
                .findByAttendanceDate(noRecordsDate))
                .thenReturn(List.of());

        assertThat(
                attendanceService.listByDate(noRecordsDate)
        ).isEmpty();

        verify(attendanceRepository)
                .findByAttendanceDate(noRecordsDate);
    }
}
