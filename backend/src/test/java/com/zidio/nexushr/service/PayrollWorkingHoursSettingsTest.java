package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Company;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.CompanyWorkingHoursSettings;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.CompanyRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.LeaveRequestRepository;
import com.zidio.nexushr.repository.PayrollRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PayrollWorkingHoursSettingsTest {

    private CompanyWorkingHoursSettingsService settingsService;
    private PayrollService payrollService;
    private ExcelPayrollService excelPayrollService;

    @BeforeEach
    void setUp() {
        settingsService = mock(CompanyWorkingHoursSettingsService.class);

        payrollService = new PayrollService(
                mock(PayrollRepository.class),
                mock(EmployeeRepository.class),
                mock(AttendanceRepository.class),
                mock(NotificationService.class),
                mock(LeaveRequestRepository.class)
        );

        excelPayrollService = new ExcelPayrollService(
                mock(PayrollRepository.class),
                mock(EmployeeRepository.class),
                mock(CompanyRepository.class),
                mock(AttendanceRepository.class),
                mock(NotificationService.class)
        );

        ReflectionTestUtils.setField(
                payrollService, "workingHoursSettingsService", settingsService
        );

        ReflectionTestUtils.setField(
                excelPayrollService, "workingHoursSettingsService", settingsService
        );
    }

    private CompanyWorkingHoursSettings settings(String code, int minutes) {
        CompanyWorkingHoursSettings settings = new CompanyWorkingHoursSettings();
        settings.setCompanyCode(code);
        settings.setDailyRequiredMinutes(minutes);
        return settings;
    }

    @Test
    void payrollServiceUsesCyondSettings() {
        when(settingsService.getSettings("CYOND"))
                .thenReturn(settings("CYOND", 480));

        int result = ReflectionTestUtils.invokeMethod(
                payrollService, "dailyRequiredMinutes", "CYOND"
        );

        assertEquals(480, result);
        verify(settingsService).getSettings("CYOND");
    }

    @Test
    void payrollServiceMapsGgeaToGorleSettings() {
        when(settingsService.getSettings("GORLE"))
                .thenReturn(settings("GORLE", 510));

        int result = ReflectionTestUtils.invokeMethod(
                payrollService, "dailyRequiredMinutes", "GGEA"
        );

        assertEquals(510, result);
        verify(settingsService).getSettings("GORLE");
        verify(settingsService, never()).getSettings("GGEA");
    }

    @Test
    void payrollServiceFallsBackWhenSettingsAreMissing() {
        when(settingsService.getSettings("UNKNOWN"))
                .thenThrow(new IllegalArgumentException("Unknown company"));

        int result = ReflectionTestUtils.invokeMethod(
                payrollService, "dailyRequiredMinutes", "UNKNOWN"
        );

        assertEquals(540, result);
    }

    @Test
    void excelPayrollServiceUsesCyondSettings() {
        when(settingsService.getSettings("CYOND"))
                .thenReturn(settings("CYOND", 480));

        int result = ReflectionTestUtils.invokeMethod(
                excelPayrollService, "dailyRequiredMinutes", "CYOND"
        );

        assertEquals(480, result);
        verify(settingsService).getSettings("CYOND");
    }

    @Test
    void excelPayrollServiceMapsGgeaToGorleSettings() {
        when(settingsService.getSettings("GORLE"))
                .thenReturn(settings("GORLE", 510));

        int result = ReflectionTestUtils.invokeMethod(
                excelPayrollService, "dailyRequiredMinutes", "GGEA"
        );

        assertEquals(510, result);
        verify(settingsService).getSettings("GORLE");
        verify(settingsService, never()).getSettings("GGEA");
    }

    @Test
    void excelPayrollServiceFallsBackWhenSettingsAreMissing() {
        when(settingsService.getSettings("UNKNOWN"))
                .thenThrow(new IllegalArgumentException("Unknown company"));

        int result = ReflectionTestUtils.invokeMethod(
                excelPayrollService, "dailyRequiredMinutes", "UNKNOWN"
        );

        assertEquals(540, result);
    }

    private com.zidio.nexushr.web.dto.PayrollAutoComponentsResponse calculateMonthlyPayroll(
            String companyCode,
            int configuredMinutes) {

        Company company = new Company();
        company.setCode(companyCode);
        company.setName(companyCode);
        company.setActive(true);

        Employee employee = new Employee();
        employee.setId(100L);
        employee.setEmployeeCode("TEST-100");
        employee.setCompany(company);
        employee.setJoiningDate(java.time.LocalDate.of(2020, 1, 1));

        AttendanceRepository attendanceRepository = mock(AttendanceRepository.class);
        LeaveRequestRepository leaveRequestRepository = mock(LeaveRequestRepository.class);

        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(100L), any(), any()))
                .thenReturn(java.util.Collections.emptyList());

        when(leaveRequestRepository.findByEmployee_IdAndStatus(
                eq(100L), any()))
                .thenReturn(java.util.Collections.emptyList());

        CompanyWorkingHoursSettingsService companySettings =
                mock(CompanyWorkingHoursSettingsService.class);

        when(companySettings.getSettings(
                companyCode.equalsIgnoreCase("GGEA") ? "GORLE" : companyCode))
                .thenReturn(settings(
                        companyCode.equalsIgnoreCase("GGEA") ? "GORLE" : companyCode,
                        configuredMinutes));

        PayrollService service = new PayrollService(
                mock(PayrollRepository.class),
                mock(EmployeeRepository.class),
                attendanceRepository,
                mock(NotificationService.class),
                leaveRequestRepository
        );

        ReflectionTestUtils.setField(
                service, "workingHoursSettingsService", companySettings);

        return ReflectionTestUtils.invokeMethod(
                service,
                "calculateAutoComponents",
                employee,
                "2027-02",
                new java.math.BigDecimal("50000")
        );
    }

    @Test
    void monthlyPayrollUsesCompanySpecificDailyMinutes() {
        var cyond = calculateMonthlyPayroll("CYOND", 480);
        var gorle = calculateMonthlyPayroll("GORLE", 510);

        assertEquals(24, cyond.businessDays());
        assertEquals(24 * 480, cyond.expectedWorkMinutes());

        assertEquals(23, gorle.businessDays());
        assertEquals(23 * 510, gorle.expectedWorkMinutes());
    }

    @Test
    void monthlyPayrollMapsGgeaToGorleSettings() {
        var response = calculateMonthlyPayroll("GGEA", 510);

        assertEquals(23, response.businessDays());
        assertEquals(23 * 510, response.expectedWorkMinutes());
    }

    @Test
    void monthlyPayrollKeepsCompanySettingsIndependent() {
        var cyond = calculateMonthlyPayroll("CYOND", 480);
        var gorle = calculateMonthlyPayroll("GORLE", 540);

        assertEquals(24 * 480, cyond.expectedWorkMinutes());
        assertEquals(23 * 540, gorle.expectedWorkMinutes());
    }

    private com.zidio.nexushr.domain.PayrollRecord calculateExcelMonthlyPayroll(
            String companyCode,
            int configuredMinutes) throws Exception {

        Company company = new Company();
        company.setCode(companyCode);
        company.setName(companyCode);
        company.setActive(true);

        Employee employee = new Employee();
        employee.setId(200L);
        employee.setEmployeeCode("EXCEL-200");
        employee.setCompany(company);
        employee.setJoiningDate(java.time.LocalDate.of(2020, 1, 1));
        employee.setBaseSalary(new java.math.BigDecimal("50000"));

        AttendanceRepository attendanceRepository = mock(AttendanceRepository.class);
        when(attendanceRepository.findByEmployee_IdAndAttendanceDateBetween(
                eq(200L), any(), any()))
                .thenReturn(java.util.Collections.emptyList());

        ExcelPayrollService service = new ExcelPayrollService(
                mock(PayrollRepository.class),
                mock(EmployeeRepository.class),
                mock(CompanyRepository.class),
                attendanceRepository,
                mock(NotificationService.class)
        );

        String settingsCode = companyCode.equalsIgnoreCase("GGEA")
                ? "GORLE" : companyCode;

        CompanyWorkingHoursSettingsService companySettings =
                mock(CompanyWorkingHoursSettingsService.class);

        when(companySettings.getSettings(settingsCode))
                .thenReturn(settings(settingsCode, configuredMinutes));

        ReflectionTestUtils.setField(
                service, "workingHoursSettingsService", companySettings);

        com.zidio.nexushr.domain.PayrollRecord payroll =
                new com.zidio.nexushr.domain.PayrollRecord();
        payroll.setEmployee(employee);
        payroll.setPayMonth("2027-02");

        CachedXlsx.XlsxRow row = new CachedXlsx.XlsxRow(1);

        Class<?> sheetClass = Class.forName(
                "com.zidio.nexushr.service.ExcelPayrollService$PayrollSheet");

        var components = sheetClass.getRecordComponents();
        Class<?>[] parameterTypes = new Class<?>[components.length];
        Object[] arguments = new Object[components.length];

        for (int i = 0; i < components.length; i++) {
            parameterTypes[i] = components[i].getType();

            if (components[i].getName().equals("sheetName")) {
                arguments[i] = "Test";
            } else if (components[i].getName().equals("dataStartRow")) {
                arguments[i] = 1;
            } else if (components[i].getName().equals("workingDays")) {
                arguments[i] = 24;
            } else {
                arguments[i] = null;
            }
        }

        var constructor = sheetClass.getDeclaredConstructor(parameterTypes);
        constructor.setAccessible(true);
        Object sheet = constructor.newInstance(arguments);

        ReflectionTestUtils.invokeMethod(
                service, "updatePayrollRecord", payroll, row, sheet, null);

        return payroll;
    }

    @Test
    void excelMonthlyPayrollUsesConfiguredMinutes() throws Exception {
        var cyond = calculateExcelMonthlyPayroll("CYOND", 480);
        var gorle = calculateExcelMonthlyPayroll("GORLE", 510);

        assertEquals(24, cyond.getWorkingDays());
        assertEquals(24 * 480, cyond.getExpectedWorkMinutes());
        assertEquals(new java.math.BigDecimal("8.00"), cyond.getRequiredHours());

        assertEquals(23, gorle.getWorkingDays());
        assertEquals(23 * 510, gorle.getExpectedWorkMinutes());
        assertEquals(new java.math.BigDecimal("8.50"), gorle.getRequiredHours());
    }

    @Test
    void excelMonthlyPayrollMapsGgeaToGorleSettings() throws Exception {
        var response = calculateExcelMonthlyPayroll("GGEA", 510);

        assertEquals(23, response.getWorkingDays());
        assertEquals(23 * 510, response.getExpectedWorkMinutes());
        assertEquals(new java.math.BigDecimal("8.50"), response.getRequiredHours());
    }
}
