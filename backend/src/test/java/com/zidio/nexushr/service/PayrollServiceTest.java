package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.PayrollRecord;
import com.zidio.nexushr.domain.PayrollStatus;
import com.zidio.nexushr.domain.LeaveRequest;
import com.zidio.nexushr.domain.LeaveStatus;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.PayrollRepository;
import com.zidio.nexushr.repository.LeaveRequestRepository;
import com.zidio.nexushr.web.dto.PayrollRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PayrollServiceTest {

    @Mock
    private PayrollRepository payrollRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private LeaveRequestRepository leaveRequestRepository;

        @Mock
        private AttendanceRepository attendanceRepository;

    @InjectMocks
    private PayrollService payrollService;

    private Employee employee;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(
                payrollService,
                "taxRate",
                new BigDecimal("0.10")
        );

        employee = new Employee();
        employee.setId(4L);
        employee.setEmployeeCode("E1002");
        employee.setFullName("Sara Khan");
        employee.setEmail("sara.khan@zidio.com");
        employee.setBaseSalary(new BigDecimal("110000"));
        employee.setActive(true);
        employee.setLifecycleStatus(EmployeeLifecycleStatus.ACTIVE);
    }

    @Test
    void monthlySalaryIsProportionalToScheduledWorkingHours() {
        BigDecimal monthly = new BigDecimal("24000");
        int scheduled = 24 * 8 * 60;
        assertThat(CtcSalarySplit.split(monthly, 8 * 60, scheduled).earnings()).isEqualByComparingTo("1000.00");
        assertThat(CtcSalarySplit.split(monthly, 6 * 60, scheduled).earnings()).isEqualByComparingTo("750.00");
        assertThat(CtcSalarySplit.split(monthly, scheduled, scheduled).earnings()).isEqualByComparingTo("24000.00");
    }

    @Test
    void todayPreviewUsesEligibleWorkNotOvertimeAndOnlyForCurrentMonth() {
        LocalDate today = LocalDate.now(AttendanceService.COMPANY_ZONE);
        AttendanceRecord attendance = new AttendanceRecord();
        attendance.setAttendanceDate(today);
        attendance.setCheckInTime(today.atTime(8, 0));
        attendance.setCheckOutTime(today.atTime(18, 0));
        attendance.setManualLunch(true);
        attendance.setLunchTaken(true);
        attendance.setLunchMinutes(60);
        attendance.setWorkMinutes(540);
        attendance.setOvertimeMinutes(60);
        attendance.setDeductedMinutes(30);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(4L), any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(attendance));

        var current = payrollService.autoComponents(4L, YearMonth.from(today).toString());
        assertThat(current.todayWorkedMinutes()).isEqualTo(510);
        assertThat(current.workedMinutes()).isEqualTo(540);
        assertThat(current.payableWorkedMinutes()).isEqualTo(510);
        assertThat(current.overtimeMinutes()).isEqualTo(60);
        assertThat(payrollService.autoComponents(4L, YearMonth.from(today).minusMonths(1).toString())
                .todayWorkedMinutes()).isNull();
    }

    @Test
    void monthlySalaryUsesHourlyRateFromCalendarNineHourDays() {
        employee.setAnnualCtc(new BigDecimal("600000"));
        List<AttendanceRecord> attendance = new java.util.ArrayList<>();
        int remaining = 2591;
        for (int day = 0; remaining > 0; day++) {
            AttendanceRecord record = new AttendanceRecord();
            int minutes = Math.min(480, remaining);
            LocalDate date = LocalDate.of(2026, 11, 20 + day);
            record.setAttendanceDate(date);
            record.setCheckInTime(date.atTime(9, 0));
            record.setCheckOutTime(date.atTime(9, minutes / 60, minutes % 60));
            record.setManualLunch(true);
            record.setWorkMinutes(minutes);
            attendance.add(record);
            remaining -= minutes;
        }
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-11");
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(4L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .thenReturn(attendance);
        when(payrollRepository.save(any(PayrollRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PayrollRecord result = payrollService.create(request);

        assertThat(result.getExpectedWorkMinutes()).isEqualTo(25 * 9 * 60);
        assertThat(result.getEarnedGross()).isEqualByComparingTo("9596.30");
    }

    @Test
    void multipleDaysUseOneMonthlyHoursTotal() {
        employee.setAnnualCtc(new BigDecimal("600000"));
        AttendanceRecord first = new AttendanceRecord();
        first.setAttendanceDate(LocalDate.of(2026, 11, 1));
        first.setCheckInTime(LocalDateTime.of(2026, 11, 1, 9, 0));
        first.setCheckOutTime(LocalDateTime.of(2026, 11, 1, 17, 0));
        first.setManualLunch(true);
        first.setWorkMinutes(480);
        AttendanceRecord second = new AttendanceRecord();
        second.setAttendanceDate(LocalDate.of(2026, 11, 2));
        second.setCheckInTime(LocalDateTime.of(2026, 11, 2, 9, 0));
        second.setCheckOutTime(LocalDateTime.of(2026, 11, 2, 13, 0));
        second.setManualLunch(true);
        second.setWorkMinutes(240);
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-11");
        request.setPf(new BigDecimal("100"));
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(4L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .thenReturn(List.of(first, second));
        when(payrollRepository.save(any(PayrollRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PayrollRecord result = payrollService.create(request);

        assertThat(result.getWorkedMinutes()).isEqualTo(720);
        assertThat(result.getEarnedGross()).isEqualByComparingTo("2666.67");
        assertThat(result.getGrossSalary()).isEqualByComparingTo("2666.67");
        assertThat(result.getDeductions()).isEqualByComparingTo("100.00");
        assertThat(result.getNetSalary()).isEqualByComparingTo("2566.67");
    }

    @Test
    void currentMonthUsesOnlyThatCalendarMonthsRecordedWork() {
        LocalDate today = LocalDate.now(AttendanceService.COMPANY_ZONE);
        AttendanceRecord previous = new AttendanceRecord();
        previous.setAttendanceDate(today.minusDays(2));
        previous.setCheckInTime(today.minusDays(2).atTime(9, 0));
        previous.setCheckOutTime(today.minusDays(2).atTime(17, 0));
        previous.setManualLunch(true);
        previous.setWorkMinutes(480);
        AttendanceRecord current = new AttendanceRecord();
        current.setAttendanceDate(today);
        current.setCheckInTime(today.atTime(9, 0));
        current.setCheckOutTime(today.atTime(17, 0));
        current.setManualLunch(true);
        current.setWorkMinutes(480);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(4L), any(LocalDate.class), any(LocalDate.class)))
                .thenAnswer(invocation -> {
                    assertThat(invocation.getArgument(1, LocalDate.class)).isEqualTo(today.withDayOfMonth(1));
                    return List.of(previous, current);
                });

        var result = payrollService.autoComponents(4L, YearMonth.from(today).toString());

        assertThat(result.workedMinutes()).isEqualTo(960);
    }

    @Test
    void create_creditsApprovedHalfDayCasualLeave() {
        employee.setAnnualCtc(new BigDecimal("288000"));
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        LeaveRequest leave = new LeaveRequest();
        leave.setStartDate(LocalDate.of(2026, 9, 1));
        leave.setEndDate(leave.getStartDate());
        leave.setLeaveType("CASUAL");
        leave.setHalfDay(true);
        leave.setStatus(LeaveStatus.APPROVED);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(leaveRequestRepository.findByEmployee_IdAndStatus(4L, LeaveStatus.APPROVED))
                .thenReturn(List.of(leave));
        when(payrollRepository.save(any(PayrollRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));
        PayrollRecord result = payrollService.create(request);
        assertThat(result.getWorkedMinutes()).isZero();
        assertThat(result.getEarnedGross()).isEqualByComparingTo("461.54");
        assertThat(result.getCasualLeave()).isEqualByComparingTo("0.5");
        assertThat(payrollService.autoComponents(4L, "2026-09").paidLeaveMinutes()).isEqualTo(270);
    }

    @Test
    void create_usesStoredAnnualCtcInsteadOfLegacyMonthlySalary() {
        employee.setAnnualCtc(new BigDecimal("1200000"));
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        AttendanceRecord attendance = new AttendanceRecord();
        attendance.setAttendanceDate(LocalDate.of(2026, 9, 1));
        attendance.setCheckInTime(LocalDateTime.of(2026, 9, 1, 9, 0));
        attendance.setCheckOutTime(LocalDateTime.of(2026, 9, 1, 17, 0));
        attendance.setWorkMinutes(480);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(4L), any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(attendance));
        when(payrollRepository.save(any(PayrollRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PayrollRecord result = payrollService.create(request);
        assertThat(result.getCtc()).isEqualByComparingTo("1200000");
        assertThat(result.getEarnedGross()).isEqualByComparingTo("3418.80");
        assertThat(payrollService.autoComponents(4L, "2026-09").workedMinutes()).isEqualTo(480);
    }

    @Test
    void create_annualCtcUsesMonthlyAmountAndRecordedHours() {
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        request.setCtc(new BigDecimal("1200000"));

        AttendanceRecord attendance = new AttendanceRecord();
        attendance.setAttendanceDate(LocalDate.of(2026, 9, 1));
        attendance.setCheckInTime(LocalDateTime.of(2026, 9, 1, 9, 0));
        attendance.setCheckOutTime(LocalDateTime.of(2026, 9, 1, 18, 0));
        attendance.setManualLunch(true);
        attendance.setLunchTaken(true);
        attendance.setLunchMinutes(60);
        attendance.setWorkMinutes(480);
        attendance.setOvertimeMinutes(0);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(4L), any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(attendance));
        when(payrollRepository.save(any(PayrollRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PayrollRecord result = payrollService.create(request);
        assertThat(result.getCtc()).isEqualByComparingTo("1200000");
        assertThat(result.getExpectedWorkMinutes()).isEqualTo(26 * 9 * 60);
        assertThat(result.getWorkedMinutes()).isEqualTo(540);
        assertThat(result.getWorkingDays()).isEqualTo(1);
        assertThat(result.getActualHours()).isEqualByComparingTo("9.00");
        assertThat(result.getEarnedGross()).isEqualByComparingTo("3846.15");
        assertThat(result.getOvertimeMinutes()).isZero();
        assertThat(result.getOvertime()).isEqualByComparingTo("0");
        assertThat(payrollService.autoComponents(4L, "2026-09").overtimeAmount()).isEqualByComparingTo("0");
    }

    @Test
    void create_rejectsDeductionsThatExceedEarnedPay() {

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        request.setOtherDeductions(new BigDecimal("2000"));

        when(employeeRepository.findById(4L))
                .thenReturn(Optional.of(employee));

        when(payrollRepository.existsByEmployee_IdAndPayMonth(
                4L,
                "2026-09"
        )).thenReturn(false);

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Total deductions cannot exceed gross salary");

        verify(payrollRepository, never()).save(any(PayrollRecord.class));
    }

    @Test
    void create_usesZeroOtherDeductions_whenNotProvided() {

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");

        when(employeeRepository.findById(4L))
                .thenReturn(Optional.of(employee));

        when(payrollRepository.existsByEmployee_IdAndPayMonth(
                4L,
                "2026-09"
        )).thenReturn(false);

        when(payrollRepository.save(any(PayrollRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        PayrollRecord result = payrollService.create(request);

        assertThat(result.getOtherDeductions())
                .isEqualByComparingTo("0.00");
        assertThat(result.getTaxAmount())
                .isEqualByComparingTo("0.00");
        assertThat(result.getDeductions())
                .isEqualByComparingTo("0.00");
        assertThat(result.getGrossSalary())
                .isEqualByComparingTo("0.00");
        assertThat(result.getNetSalary())
                .isEqualByComparingTo("0.00");
        assertThat(result.getStatus())
                .isEqualTo(PayrollStatus.GENERATED);
    }

    @Test
    void create_rejectsMissingEmployeeId() {

        PayrollRequest request = new PayrollRequest();
        request.setPayMonth("2026-09");

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Employee ID is required");

        verifyNoInteractions(employeeRepository, payrollRepository);
    }

    @Test
    void create_rejectsMissingPayMonth() {

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Pay month is required");

        verifyNoInteractions(employeeRepository, payrollRepository);
    }

    @Test
    void create_rejectsInvalidPayMonth() {

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("09-2026");

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("YYYY-MM");

        verifyNoInteractions(employeeRepository, payrollRepository);
    }

    @Test
    void create_rejectsUnknownEmployee() {

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(999L);
        request.setPayMonth("2026-09");

        when(employeeRepository.findById(999L))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Employee not found");

        verify(payrollRepository, never())
                .save(any(PayrollRecord.class));
    }

    @Test
    void create_rejectsInactiveEmployee() {

        employee.setActive(false);

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");

        when(employeeRepository.findById(4L))
                .thenReturn(Optional.of(employee));

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("active employee");

        verify(payrollRepository, never())
                .save(any(PayrollRecord.class));
    }

    @Test
    void create_rejectsEmployeeNotInActiveLifecycle() {

        employee.setLifecycleStatus(
                EmployeeLifecycleStatus.OFFBOARDING
        );

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");

        when(employeeRepository.findById(4L))
                .thenReturn(Optional.of(employee));

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("active employee");

        verify(payrollRepository, never())
                .save(any(PayrollRecord.class));
    }

    @Test
    void create_rejectsNegativeOtherDeductions() {

        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        request.setOtherDeductions(new BigDecimal("-1"));

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("cannot be negative");

        verifyNoInteractions(employeeRepository, payrollRepository);
    }

    @Test
    void create_recalculatesExistingGeneratedPayroll() {
        employee.setAnnualCtc(new BigDecimal("600000"));
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        PayrollRecord existing = new PayrollRecord();
        existing.setEmployee(employee);
        existing.setPayMonth("2026-09");
        existing.setStatus(PayrollStatus.GENERATED);
        AttendanceRecord attendance = new AttendanceRecord();
        attendance.setAttendanceDate(LocalDate.of(2026, 9, 1));
        attendance.setCheckInTime(LocalDateTime.of(2026, 9, 1, 9, 0));
        attendance.setCheckOutTime(LocalDateTime.of(2026, 9, 1, 17, 0));
        attendance.setWorkMinutes(480);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(payrollRepository.existsByEmployee_IdAndPayMonth(4L, "2026-09")).thenReturn(true);
        when(payrollRepository.findByEmployee_IdAndPayMonth(4L, "2026-09")).thenReturn(Optional.of(existing));
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(4L), any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(attendance));
        when(payrollRepository.save(existing)).thenReturn(existing);

        PayrollRecord result = payrollService.create(request);

        assertThat(result).isSameAs(existing);
        assertThat(result.getCtc()).isEqualByComparingTo("600000");
        assertThat(result.getWorkedMinutes()).isEqualTo(480);
        verify(payrollRepository).save(existing);
    }

    @Test
    void create_rejectsChangesToPaidPayroll() {
        PayrollRequest request = new PayrollRequest();
        request.setEmployeeId(4L);
        request.setPayMonth("2026-09");
        PayrollRecord paid = new PayrollRecord();
        paid.setStatus(PayrollStatus.PAID);
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(employee));
        when(payrollRepository.existsByEmployee_IdAndPayMonth(4L, "2026-09")).thenReturn(true);
        when(payrollRepository.findByEmployee_IdAndPayMonth(4L, "2026-09")).thenReturn(Optional.of(paid));

        assertThatThrownBy(() -> payrollService.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Paid payroll cannot be changed");
        verify(payrollRepository, never()).save(any(PayrollRecord.class));
    }

    @Test
    void findAll_returnsPayrollRecords() {

        PayrollRecord record = new PayrollRecord();
        record.setId(1L);
        record.setEmployee(employee);
        record.setPayMonth("2026-07");

        when(payrollRepository.findAll())
                .thenReturn(List.of(record));

        List<PayrollRecord> result = payrollService.findAll();

        assertThat(result).containsExactly(record);
        verify(payrollRepository).findAll();
    }

    @Test
    void findAll_returnsEmptyList_whenNoRecords() {

        when(payrollRepository.findAll())
                .thenReturn(List.of());

        assertThat(payrollService.findAll()).isEmpty();

        verify(payrollRepository).findAll();
    }
}
