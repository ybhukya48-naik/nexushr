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
import com.zidio.nexushr.web.dto.AttendancePenaltyDetail;
import com.zidio.nexushr.web.dto.PayrollRequest;
import com.zidio.nexushr.web.dto.PayrollEditRequest;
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

    @Autowired(required = false)
    private CompanyWorkingHoursSettingsService workingHoursSettingsService;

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
        boolean autoFromAttendance = !Boolean.FALSE.equals(request.getAutoFromAttendance());
        int eligibleMinutes = autoFromAttendance
                ? hours.payableWorkedMinutes() + hours.paidLeaveMinutes()
                : hours.expectedWorkMinutes();

        CtcSalarySplit.Parts parts = CtcSalarySplit.split(
                monthlyCtc,
                eligibleMinutes,
                hours.expectedWorkMinutes()
        );
        BigDecimal basicSalary = parts.basic();
        BigDecimal hra = parts.hra();
        BigDecimal incentives = amount(request.getBonus());
        BigDecimal taxAmount = amount(request.getTds());
        BigDecimal otherDeductions = amount(request.getOtherDeductions());

        validateNonNegative("Incentives", incentives);
        validateNonNegative("TDS", taxAmount);
        validateNonNegative("Other deductions", otherDeductions);

        BigDecimal grossSalary = parts.earnings()
                .add(incentives)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal leaveDeduction = amount(request.getLeaveDeduction());
        BigDecimal pf = amount(request.getPf());
        BigDecimal esi = amount(request.getEsi());
        BigDecimal professionalTax = amount(request.getPt());

        validateNonNegative("PF", pf);
        validateNonNegative("Insurance", esi);
        validateNonNegative("Professional tax", professionalTax);
        validateNonNegative("Leave deduction", leaveDeduction);

        BigDecimal deductions = taxAmount
                .add(pf)
                .add(esi)
                .add(professionalTax)
                .add(otherDeductions)
                .add(leaveDeduction)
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
        payrollRecord.setActualHours(BigDecimal.valueOf(hours.workedMinutes())
                .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP));
        payrollRecord.setWorkingDays(hours.presentDays());
        int dailyRequiredMinutes = dailyRequiredMinutes(employee);
        payrollRecord.setCasualLeave(BigDecimal.valueOf(hours.approvedCasualLeaveMinutes())
                .divide(BigDecimal.valueOf(dailyRequiredMinutes), 2, RoundingMode.HALF_UP));
        payrollRecord.setRequiredHours(BigDecimal.valueOf(dailyRequiredMinutes)
                .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP));

        payrollRecord.setGrossSalary(grossSalary);
        payrollRecord.setTaxAmount(taxAmount);
        payrollRecord.setPf(pf);
        payrollRecord.setEsi(esi);
        payrollRecord.setPt(professionalTax);
        payrollRecord.setLeaveDeduction(leaveDeduction);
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

    public PayrollRecord updateManual(Long id, PayrollEditRequest request) {

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Salary edit details are required"
            );
        }

        PayrollRecord payroll = findById(id);

        if (payroll.getStatus() == PayrollStatus.PAID) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Paid payroll records cannot be edited"
            );
        }

        validateRequestAmount("Basic salary", request.basicSalary());
        validateRequestAmount("HRA", request.hra());
        validateRequestAmount("Conveyance", request.conveyance());
        validateRequestAmount("Medical", request.medical());
        validateRequestAmount("Other allowance", request.otherAllowance());
        validateRequestAmount("Bonus", request.bonus());
        validateRequestAmount("PF", request.pf());
        validateRequestAmount("ESI", request.esi());
        validateRequestAmount("Professional tax", request.pt());
        validateRequestAmount("TDS", request.tds());
        validateRequestAmount("Leave deduction", request.leaveDeduction());
        validateRequestAmount("Other deductions", request.otherDeductions());

        BigDecimal basic = amount(request.basicSalary());
        BigDecimal hra = amount(request.hra());
        BigDecimal conveyance = amount(request.conveyance());
        BigDecimal medical = amount(request.medical());
        BigDecimal otherAllowance = amount(request.otherAllowance());
        BigDecimal bonus = amount(request.bonus());

        BigDecimal pf = amount(request.pf());
        BigDecimal esi = amount(request.esi());
        BigDecimal pt = amount(request.pt());
        BigDecimal tds = amount(request.tds());
        BigDecimal leaveDeduction = amount(request.leaveDeduction());
        BigDecimal otherDeductions = amount(request.otherDeductions());

        BigDecimal earnedGross = basic
                .add(hra)
                .add(conveyance)
                .add(medical)
                .add(otherAllowance);

        BigDecimal gross = earnedGross.add(bonus);

        BigDecimal deductions = pf
                .add(esi)
                .add(pt)
                .add(tds)
                .add(leaveDeduction)
                .add(otherDeductions);

        BigDecimal net = gross.subtract(deductions);

        if (net.compareTo(ZERO) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Total deductions cannot exceed total earnings"
            );
        }

        payroll.setBasicSalary(basic);
        payroll.setHra(hra);
        payroll.setConveyance(conveyance);
        payroll.setMedical(medical);
        payroll.setOthers(otherAllowance);
        payroll.setBonus(bonus);

        payroll.setPf(pf);
        payroll.setEsi(esi);
        payroll.setPt(pt);
        payroll.setTaxAmount(tds);
        payroll.setLeaveDeduction(leaveDeduction);
        payroll.setOtherDeductions(otherDeductions);

        payroll.setEarnedGross(earnedGross);
        payroll.setGrossSalary(gross);
        payroll.setDeductions(deductions);
        payroll.setNetSalary(net);

        payroll.setStatus(PayrollStatus.GENERATED);

        return payrollRepository.save(payroll);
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


    private int dailyRequiredMinutes(com.zidio.nexushr.domain.Employee employee) {
        String companyCode = employee == null || employee.getCompany() == null
                ? null : employee.getCompany().getCode();

        int fallback = dailyRequiredMinutes(companyCode);

        if (workingHoursSettingsService == null || employee == null) {
            return fallback;
        }

        try {
            int configured = workingHoursSettingsService
                    .effectiveDailyRequiredMinutes(employee);
            return configured > 0 ? configured : fallback;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return fallback;
        }
    }
    private int dailyRequiredMinutes(String companyCode) {
        int fallback = standardDailyMinutes > 0 ? standardDailyMinutes : 540;
        if (workingHoursSettingsService == null || companyCode == null || companyCode.isBlank()) {
            return fallback;
        }

        String normalizedCode = companyCode.trim().toUpperCase(java.util.Locale.ROOT);
        if (normalizedCode.contains("GGEA")) {
            normalizedCode = "GORLE";
        }

        try {
            int configured = workingHoursSettingsService.getSettings(normalizedCode)
                    .getDailyRequiredMinutes();
            return configured > 0 ? configured : fallback;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return fallback;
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
        int dailyMinutes = dailyRequiredMinutes(employee);
        int expectedWorkMinutes = businessDays * dailyMinutes;

        List<AttendanceRecord> records = attendanceRepository
                .findByEmployee_IdAndAttendanceDateBetween(
                        employee.getId(),
                        startDate,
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
        int payableWorkedMinutes = Math.max(0, workedMinutes - deductedMinutes);

        int attendancePenaltyMinutes = records.stream()
                .mapToInt(record -> Math.max(0,
                        record.getDeductedMinutes() == null ? 0 : record.getDeductedMinutes()))
                .sum();

        long lateFlagCount = records.stream()
                .filter(record -> Boolean.TRUE.equals(record.getLateWarning()))
                .count();

        long yellowFlagCount = records.stream()
                .filter(record -> Boolean.TRUE.equals(record.getYellowFlag()))
                .count();

        long redFlagCount = records.stream()
                .filter(record -> Boolean.TRUE.equals(record.getRedFlag()))
                .count();

        List<AttendancePenaltyDetail> attendancePenaltyDetails = records.stream()
                .filter(record -> Boolean.TRUE.equals(record.getLateWarning())
                        || Boolean.TRUE.equals(record.getYellowFlag())
                        || Boolean.TRUE.equals(record.getRedFlag())
                        || (record.getDeductedMinutes() != null
                                && record.getDeductedMinutes() > 0))
                .sorted(java.util.Comparator.comparing(
                        AttendanceRecord::getAttendanceDate,
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .map(record -> new AttendancePenaltyDetail(
                        record.getAttendanceDate(),
                        Boolean.TRUE.equals(record.getLateWarning()),
                        Boolean.TRUE.equals(record.getYellowFlag()),
                        Boolean.TRUE.equals(record.getRedFlag()),
                        Math.max(0, record.getDeductedMinutes() == null
                                ? 0 : record.getDeductedMinutes()),
                        record.getPenaltyNote()))
                .toList();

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
        int shortfallMinutes = Math.max(
                0, expectedWorkMinutes - payableWorkedMinutes - paidLeaveMinutes);

        int unpaidLeaveMinutes = calculateUnpaidLeaveMinutes(employee, payMonth);

        BigDecimal unpaidLeaveDeduction = expectedWorkMinutes > 0
                ? basicSalary.divide(
                        BigDecimal.valueOf(expectedWorkMinutes),
                        8,
                        RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(unpaidLeaveMinutes))
                        .setScale(2, RoundingMode.HALF_UP)
                : ZERO.setScale(2, RoundingMode.HALF_UP);

        int actualWorkingDays = (int) records.stream()
                .filter(record -> record.getCheckInTime() != null
                        && record.getAttendanceDate() != null
                        && !record.getAttendanceDate().isAfter(now.toLocalDate()))
                .map(AttendanceRecord::getAttendanceDate)
                .distinct()
                .count();

        BigDecimal dailyEarnings = businessDays > 0
                ? basicSalary.divide(BigDecimal.valueOf(businessDays), 2, RoundingMode.HALF_UP)
                : ZERO;
        BigDecimal dailyWorkingHours = actualWorkingDays > 0
                ? BigDecimal.valueOf(workedMinutes)
                        .divide(BigDecimal.valueOf(actualWorkingDays), 4, RoundingMode.HALF_UP)
                        .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP)
                : ZERO;

        if (expectedWorkMinutes <= 0) {
            return new PayrollAutoComponentsResponse(
                    employee.getId(),
                    employee.getEmployeeCode(),
                    payMonth,
                    basicSalary.setScale(2, RoundingMode.HALF_UP),
                    businessDays,
                    presentDays,
                    actualWorkingDays,
                    0,
                    workedMinutes,
                    payableWorkedMinutes,
                    todayWorkedMinutes,
                    casualLeave.approvedMinutes(),
                    paidLeaveMinutes,
                    0,
                    overtimeMinutes,
                    dailyEarnings,
                    dailyWorkingHours,
                    ZERO.setScale(2, RoundingMode.HALF_UP),
                    ZERO.setScale(2, RoundingMode.HALF_UP),
                    unpaidLeaveMinutes,
                    unpaidLeaveDeduction,
                    basicSalary.setScale(2, RoundingMode.HALF_UP),
                    attendancePenaltyMinutes,
                    lateFlagCount,
                    yellowFlagCount,
                    redFlagCount,
                    attendancePenaltyDetails,
                    ZERO.setScale(2, RoundingMode.HALF_UP)
            );
        }

        BigDecimal expectedMinutesValue = BigDecimal.valueOf(expectedWorkMinutes);
        BigDecimal perMinuteRate = basicSalary
                .divide(expectedMinutesValue, 8, RoundingMode.HALF_UP);

        BigDecimal leaveDeduction = perMinuteRate
                .multiply(BigDecimal.valueOf(shortfallMinutes))
                .setScale(2, RoundingMode.HALF_UP);


        int shortfallWithoutAttendancePenalties = Math.max(
                0, expectedWorkMinutes - workedMinutes - paidLeaveMinutes);

        int attendancePenaltyShortfallMinutes = Math.max(
                0, shortfallMinutes - shortfallWithoutAttendancePenalties);

        BigDecimal attendancePenaltyDeduction = perMinuteRate
                .multiply(BigDecimal.valueOf(attendancePenaltyShortfallMinutes))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal overtimeAmount = ZERO.setScale(2, RoundingMode.HALF_UP);

        BigDecimal monthlyPayable = basicSalary
                .subtract(leaveDeduction)
                .add(overtimeAmount)
                .max(ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        return new PayrollAutoComponentsResponse(
                employee.getId(),
                employee.getEmployeeCode(),
                payMonth,
                basicSalary.setScale(2, RoundingMode.HALF_UP),
                businessDays,
                presentDays,
                actualWorkingDays,
                expectedWorkMinutes,
                workedMinutes,
                payableWorkedMinutes,
                todayWorkedMinutes,
                casualLeave.approvedMinutes(),
                paidLeaveMinutes,
                shortfallMinutes,
                overtimeMinutes,
                dailyEarnings,
                dailyWorkingHours,
                overtimeAmount,
                leaveDeduction,
                unpaidLeaveMinutes,
                unpaidLeaveDeduction,
                monthlyPayable,
                attendancePenaltyMinutes,
                lateFlagCount,
                yellowFlagCount,
                redFlagCount,
                attendancePenaltyDetails,
                ZERO.setScale(2, RoundingMode.HALF_UP)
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

    private int calculateUnpaidLeaveMinutes(Employee employee, String payMonth) {
        YearMonth month = YearMonth.parse(payMonth);
        LocalDate startDate = month.atDay(1);
        LocalDate endDate = month.atEndOfMonth();

        LocalDate effectiveStart = employee.getJoiningDate() != null
                && employee.getJoiningDate().isAfter(startDate)
                ? employee.getJoiningDate()
                : startDate;

        if (effectiveStart.isAfter(endDate)) {
            return 0;
        }

        String companyCode = employee.getCompany() == null
                ? ""
                : employee.getCompany().getCode();

        boolean gorle = HoursPayPolicy.gorle(companyCode);
        Set<LocalDate> holidays = holidayDates(
                effectiveStart, endDate, companyCode);

        List<AttendanceRecord> records = attendanceRepository
                .findByEmployee_IdAndAttendanceDateBetween(
                        employee.getId(), effectiveStart, endDate);

        List<com.zidio.nexushr.domain.LeaveRequest> approvedLeaves =
                leaveRequestRepository.findByEmployee_IdAndStatus(
                        employee.getId(), LeaveStatus.APPROVED);

        return UnpaidLeaveCalculator.calculate(
                approvedLeaves,
                records,
                effectiveStart,
                endDate,
                gorle,
                holidays,
                java.time.LocalDateTime.now(
                        java.time.ZoneId.of("Asia/Kolkata")));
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

        if (code == null || code.isBlank() || code.equalsIgnoreCase(companyCode)) {
            return true;
        }

        return "CYOND".equalsIgnoreCase(code)
                && HoursPayPolicy.gorle(companyCode)
                && holiday.getHolidayDate() != null
                && holiday.getHolidayDate().getYear() == 2027;
    }
}

