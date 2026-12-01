package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.PayrollRecord;
import com.zidio.nexushr.domain.PayrollStatus;
import com.zidio.nexushr.domain.NotificationChannel;
import com.zidio.nexushr.domain.NotificationType;
import com.zidio.nexushr.domain.CompanyHoliday;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.CompanyHolidayRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.service.NotificationService;
import com.zidio.nexushr.repository.PayrollRepository;
import com.zidio.nexushr.repository.LeaveRequestRepository;
import com.zidio.nexushr.domain.LeaveStatus;
import com.zidio.nexushr.web.dto.PayrollAutoComponentsResponse;
import com.zidio.nexushr.web.dto.PayrollRequest;
import com.zidio.nexushr.web.dto.PayslipResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional
public class PayrollService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final PayrollRepository payrollRepository;
    private final EmployeeRepository employeeRepository;
        private final AttendanceRepository attendanceRepository;
    private final NotificationService notificationService;
    private final LeaveRequestRepository leaveRequestRepository;

    @Autowired(required = false)
    private CompanyHolidayRepository companyHolidayRepository;

    @Value("${app.payroll.tax-rate:0.10}")
    private BigDecimal taxRate;

        @Value("${app.attendance.standard-daily-minutes:540}")
        private int standardDailyMinutes;

    public PayrollService(
            PayrollRepository payrollRepository,
            EmployeeRepository employeeRepository,
                        AttendanceRepository attendanceRepository,
            NotificationService notificationService,
            LeaveRequestRepository leaveRequestRepository) {

        this.payrollRepository = payrollRepository;
        this.employeeRepository = employeeRepository;
                this.attendanceRepository = attendanceRepository;
        this.notificationService = notificationService;
        this.leaveRequestRepository = leaveRequestRepository;
    }

    public PayrollRecord create(PayrollRequest request) {

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Payroll request is required"
            );
        }

        if (request.getEmployeeId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Employee ID is required"
            );
        }

        validatePayMonth(request.getPayMonth());

        if (taxRate == null ||
                taxRate.compareTo(ZERO) < 0 ||
                taxRate.compareTo(BigDecimal.ONE) > 0) {

            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Payroll tax rate must be between 0 and 1"
            );
        }

        // Validate request-provided payroll components before employee lookup.
        // This preserves clear 400 validation errors for invalid amounts.
        validateRequestAmount("Basic salary", request.getBasicSalary());
        validateRequestAmount("HRA", request.getHra());
        validateRequestAmount("Bonus", request.getBonus());
        validateRequestAmount("Overtime", request.getOvertime());
        validateRequestAmount("PF", request.getPf());
        validateRequestAmount("Leave deduction", request.getLeaveDeduction());
        validateRequestAmount("Other deductions", request.getOtherDeductions());

        Employee employee = employeeRepository.findById(
                request.getEmployeeId()
        ).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Employee not found: " + request.getEmployeeId()
        ));

        if (!employee.isActive() ||
                employee.getLifecycleStatus() != EmployeeLifecycleStatus.ACTIVE) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Payroll can only be generated for an active employee"
            );
        }

        BigDecimal requestedCtc = amount(request.getCtc());
        validateNonNegative("CTC", requestedCtc);
        boolean hasBase = employee.getBaseSalary() != null
                && employee.getBaseSalary().compareTo(ZERO) > 0;
        boolean hasAnnualCtc = employee.getAnnualCtc() != null && employee.getAnnualCtc().signum() > 0;
        if (!hasBase && !hasAnnualCtc && requestedCtc.compareTo(ZERO) <= 0 && request.getBasicSalary() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Enter a yearly CTC, or save a base salary greater than zero"
            );
        }

        PayrollRecord existing = null;
        if (payrollRepository.existsByEmployee_IdAndPayMonth(
                employee.getId(),
                request.getPayMonth()
        )) {
            existing = payrollRepository.findByEmployee_IdAndPayMonth(
                    employee.getId(), request.getPayMonth()).orElse(null);
            if (existing != null && existing.getStatus() == PayrollStatus.PAID) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Paid payroll cannot be changed for employee " + employee.getId()
                                + " and month " + request.getPayMonth()
                );
            }
        }

        BigDecimal monthlyCtc = requestedCtc.compareTo(ZERO) > 0
                ? requestedCtc.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP)
                : hasAnnualCtc
                ? EmployeeCtc.monthly(employee)
                : hasBase
                ? employee.getBaseSalary()
                : amount(request.getBasicSalary());
        BigDecimal yearlyCtc = requestedCtc.compareTo(ZERO) > 0
                ? requestedCtc
                : hasAnnualCtc ? employee.getAnnualCtc()
                : monthlyCtc.multiply(BigDecimal.valueOf(12)).setScale(2, RoundingMode.HALF_UP);

        PayrollAutoComponentsResponse hours = calculateAutoComponents(
                employee,
                request.getPayMonth(),
                monthlyCtc
        );
        CtcSalarySplit.Parts parts = CtcSalarySplit.split(
                monthlyCtc,
                hours.workedMinutes() + hours.paidLeaveMinutes(),
                hours.expectedWorkMinutes()
        );
        BigDecimal basicSalary = parts.basic();
        BigDecimal hra = parts.hra();
        BigDecimal incentives = amount(request.getBonus());
        BigDecimal pf = amount(request.getPf());
        BigDecimal esi = amount(request.getEsi());
        BigDecimal professionalTax = amount(request.getPt());
        BigDecimal taxAmount = amount(request.getTds());
        BigDecimal otherDeductions = amount(request.getOtherDeductions());

        validateNonNegative("Incentives", incentives);
        validateNonNegative("PF", pf);
        validateNonNegative("Insurance", esi);
        validateNonNegative("Professional tax", professionalTax);
        validateNonNegative("TDS", taxAmount);
        validateNonNegative("Other deductions", otherDeductions);

        BigDecimal grossSalary = parts.earnings()
                .add(incentives)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal deductions = taxAmount
                .add(pf)
                .add(esi)
                .add(professionalTax)
                .add(otherDeductions)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal netSalary = grossSalary
                .subtract(deductions)
                .setScale(2, RoundingMode.HALF_UP);

        if (netSalary.compareTo(ZERO) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Total deductions cannot exceed gross salary"
            );
        }

        PayrollRecord payrollRecord = existing == null ? new PayrollRecord() : existing;

        payrollRecord.setEmployee(employee);
        payrollRecord.setPayMonth(request.getPayMonth());

        payrollRecord.setCtc(yearlyCtc);
        payrollRecord.setBasicSalary(basicSalary);
        payrollRecord.setHra(hra);
        payrollRecord.setConveyance(parts.conveyance());
        payrollRecord.setMedical(parts.medical());
        payrollRecord.setOthers(parts.otherAllowance());
        payrollRecord.setEarnedGross(parts.earnings());
        payrollRecord.setBonus(incentives);
        payrollRecord.setOvertime(ZERO.setScale(2, RoundingMode.HALF_UP));
        payrollRecord.setWorkingDays(hours.businessDays());
        payrollRecord.setActualHours(BigDecimal.valueOf(hours.workedMinutes())
                .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP));
        payrollRecord.setCasualLeave(BigDecimal.valueOf(hours.approvedCasualLeaveMinutes())
                .divide(BigDecimal.valueOf(AttendanceRules.WORK_MINUTES), 2, RoundingMode.HALF_UP));
        payrollRecord.setRequiredHours(BigDecimal.valueOf(8));

        payrollRecord.setGrossSalary(grossSalary);
        payrollRecord.setTaxAmount(taxAmount);
        payrollRecord.setPf(pf);
        payrollRecord.setEsi(esi);
        payrollRecord.setPt(professionalTax);
        payrollRecord.setLeaveDeduction(ZERO.setScale(2, RoundingMode.HALF_UP));
        payrollRecord.setOtherDeductions(otherDeductions);

        payrollRecord.setDeductions(deductions);
        payrollRecord.setNetSalary(netSalary);

        payrollRecord.setExpectedWorkMinutes(hours.expectedWorkMinutes());
        payrollRecord.setWorkedMinutes(hours.workedMinutes());
        payrollRecord.setShortfallMinutes(hours.shortfallMinutes());
        payrollRecord.setOvertimeMinutes(hours.overtimeMinutes());

        payrollRecord.setStatus(PayrollStatus.GENERATED);

        return payrollRepository.save(payrollRecord);
    }

    @Transactional(readOnly = true)
    public PayrollAutoComponentsResponse autoComponents(
            Long employeeId,
            String payMonth) {

        if (employeeId == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Employee ID is required"
            );
        }

        validatePayMonth(payMonth);

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Employee not found: " + employeeId
                ));

        BigDecimal monthly = EmployeeCtc.monthly(employee);

        return calculateAutoComponents(
                employee,
                payMonth,
                monthly
        );
    }

    @Transactional(readOnly = true)
    public List<PayrollRecord> findAll() {
        return payrollRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<PayrollRecord> findByEmployee(Long employeeId) {

        validateEmployee(employeeId);

        return payrollRepository
                .findByEmployee_IdOrderByPayMonthDesc(employeeId);
    }

    @Transactional(readOnly = true)
    public PayrollRecord findById(Long id) {

        if (id == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Payroll ID is required"
            );
        }

        return payrollRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Payroll not found: " + id
                ));
    }

    public PayrollRecord markPaid(Long id) {

        PayrollRecord payroll = findById(id);

        if (payroll.getStatus() == PayrollStatus.PAID) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payroll is already marked as PAID"
            );
        }

        payroll.setStatus(PayrollStatus.PAID);

        PayrollRecord savedPayroll = payrollRepository.save(payroll);

        Employee employee = payroll.getEmployee();

        notificationService.sendNotification(
                employee.getId(),
                "Salary Credited",
                "Your salary for " + payroll.getPayMonth()
                        + " has been credited. Net salary: "
                        + payroll.getNetSalary(),
                NotificationType.GENERAL,
                NotificationChannel.BOTH,
                employee.getEmail(),
                employee.getPhone()
        );

        return savedPayroll;
    }

    @Transactional(readOnly = true)
    public PayslipResponse getPayslip(Long id) {

        PayrollRecord payroll = findById(id);
        Employee employee = payroll.getEmployee();

        return new PayslipResponse(
                payroll.getId(),
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getFullName(),
                payroll.getPayMonth(),
                employee.getCompany().getCode(),
                employee.getCompany().getName(),
                employee.getCompany().getTagline(),
                payroll.getBasicSalary(),
                payroll.getHra(),
                payroll.getBonus(),
                payroll.getOvertime(),
                payroll.getGrossSalary(),
                payroll.getTaxAmount(),
                payroll.getPf(),
                payroll.getLeaveDeduction(),
                payroll.getOtherDeductions(),
                payroll.getDeductions(),
                payroll.getNetSalary(),
                payroll.getStatus().name(),
                payroll.getConveyance(),
                payroll.getMedical(),
                payroll.getOthers(),
                payroll.getEsi(),
                payroll.getPt(),
                payroll.getWorkedMinutes(),
                payroll.getExpectedWorkMinutes()
        );
    }

    private BigDecimal amount(BigDecimal value) {
        return value == null
                ? ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }

    private void validateRequestAmount(
            String field,
            BigDecimal value) {

        if (value != null) {
            validateNonNegative(field, value);
        }
    }

    private void validateNonNegative(
            String field,
            BigDecimal value) {

        if (value.compareTo(ZERO) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    field + " cannot be negative"
            );
        }
    }

    private void validateEmployee(Long employeeId) {

        if (employeeId == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Employee ID is required"
            );
        }

        employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Employee not found: " + employeeId
                ));
    }

    private void validatePayMonth(String payMonth) {

        if (payMonth == null || payMonth.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pay month is required"
            );
        }

        try {
            YearMonth.parse(payMonth);
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pay month must use YYYY-MM format"
            );
        }
    }

    private PayrollAutoComponentsResponse calculateAutoComponents(
            Employee employee,
            String payMonth,
            BigDecimal basicSalary) {

        YearMonth month = YearMonth.parse(payMonth);
        LocalDate startDate = month.atDay(1);
        LocalDate endDate = month.atEndOfMonth();

        LocalDate effectiveStart = employee.getJoiningDate() != null
                && employee.getJoiningDate().isAfter(startDate)
                ? employee.getJoiningDate()
                : startDate;

        boolean gorle = HoursPayPolicy.gorle(
                employee.getCompany() == null ? null : employee.getCompany().getCode());
        String companyCode = employee.getCompany() == null ? "" : employee.getCompany().getCode();
        Set<LocalDate> holidays = holidayDates(effectiveStart, endDate, companyCode);
        int businessDays = HoursPayPolicy.expectedMinutes(
                effectiveStart,
                endDate,
                gorle,
                holidays) / HoursPayPolicy.DAY_MINUTES;
        int expectedWorkMinutes = HoursPayPolicy.expectedPaidMinutes(
                effectiveStart,
                endDate,
                gorle,
                holidays);

        LocalDate attendanceStart = month.equals(YearMonth.from(LocalDate.now(ZoneId.of("Asia/Kolkata"))))
                ? LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(29)
                : startDate;
        List<AttendanceRecord> records = attendanceRepository
                .findByEmployee_IdAndAttendanceDateBetween(
                        employee.getId(),
                        attendanceStart,
                        endDate
                );

        java.time.LocalDateTime now = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Kolkata"));
        int presentDays = (int) records.stream()
                .filter(record -> record.getCheckInTime() != null && record.getAttendanceDate() != null
                        && !record.getAttendanceDate().isAfter(now.toLocalDate()))
                .map(AttendanceRecord::getAttendanceDate).distinct().count();
        int workedMinutes = records.stream()
                .mapToInt(record -> AttendanceRules.payrollMinutes(record, now))
                .sum();
        int deductedMinutes = records.stream()
                .map(AttendanceRecord::getDeductedMinutes)
                .filter(java.util.Objects::nonNull)
                .mapToInt(Integer::intValue)
                .sum();
        workedMinutes = Math.max(0, workedMinutes - deductedMinutes);

        Integer todayWorkedMinutes = month.equals(YearMonth.from(now))
                ? records.stream()
                    .filter(record -> now.toLocalDate().equals(record.getAttendanceDate()))
                    .mapToInt(record -> Math.max(0, AttendanceRules.payrollMinutes(record, now)
                            - (record.getDeductedMinutes() == null ? 0 : record.getDeductedMinutes())))
                    .sum()
                : null;

        int overtimeMinutes = records.stream()
                .map(AttendanceRecord::getOvertimeMinutes)
                .filter(java.util.Objects::nonNull)
                .mapToInt(Integer::intValue)
                .sum();

        PaidCasualLeave.Credit casualLeave = PaidCasualLeave.calculate(
                leaveRequestRepository.findByEmployee_IdAndStatus(employee.getId(), LeaveStatus.APPROVED),
                records, effectiveStart, endDate, gorle, holidays, now);
        int paidLeaveMinutes = casualLeave.creditedMinutes();
        int shortfallMinutes = Math.max(0, expectedWorkMinutes - workedMinutes - paidLeaveMinutes);

        if (expectedWorkMinutes <= 0) {
            return new PayrollAutoComponentsResponse(
                    employee.getId(),
                    employee.getEmployeeCode(),
                    payMonth,
                    businessDays,
                    presentDays,
                    0,
                    workedMinutes,
                    todayWorkedMinutes,
                    casualLeave.approvedMinutes(),
                    paidLeaveMinutes,
                    0,
                    overtimeMinutes,
                    ZERO.setScale(2, RoundingMode.HALF_UP),
                    ZERO.setScale(2, RoundingMode.HALF_UP)
            );
        }

        BigDecimal expectedMinutesValue = BigDecimal.valueOf(expectedWorkMinutes);
        BigDecimal perMinuteRate = basicSalary
                .divide(expectedMinutesValue, 8, RoundingMode.HALF_UP);

        BigDecimal leaveDeduction = perMinuteRate
                .multiply(BigDecimal.valueOf(shortfallMinutes))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal overtimeAmount = ZERO.setScale(2, RoundingMode.HALF_UP);

        return new PayrollAutoComponentsResponse(
                employee.getId(),
                employee.getEmployeeCode(),
                payMonth,
                businessDays,
                presentDays,
                expectedWorkMinutes,
                workedMinutes,
                todayWorkedMinutes,
                casualLeave.approvedMinutes(),
                paidLeaveMinutes,
                shortfallMinutes,
                overtimeMinutes,
                leaveDeduction,
                overtimeAmount
        );
    }

    private int businessDaysBetween(LocalDate start, LocalDate end) {

        if (start == null || end == null || start.isAfter(end)) {
            return 0;
        }

        int businessDays = 0;
        LocalDate date = start;

        while (!date.isAfter(end)) {
            DayOfWeek dayOfWeek = date.getDayOfWeek();

            if (dayOfWeek != DayOfWeek.SATURDAY
                    && dayOfWeek != DayOfWeek.SUNDAY) {
                businessDays++;
            }

            date = date.plusDays(1);
        }

        return businessDays;
    }

    private Set<LocalDate> holidayDates(LocalDate start, LocalDate end, String companyCode) {
        if (companyHolidayRepository == null) {
            return Set.of();
        }
        return companyHolidayRepository.findByHolidayDateBetween(start, end).stream()
                .filter(holiday -> appliesToCompany(holiday, companyCode))
                .map(CompanyHoliday::getHolidayDate)
                .collect(Collectors.toSet());
    }

    private static boolean appliesToCompany(CompanyHoliday holiday, String companyCode) {
        String code = holiday.getCompanyCode();
        return code == null || code.isBlank() || code.equalsIgnoreCase(companyCode);
    }
}
