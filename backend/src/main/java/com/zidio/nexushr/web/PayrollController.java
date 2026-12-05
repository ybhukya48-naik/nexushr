package com.zidio.nexushr.web;

import com.zidio.nexushr.domain.PayrollRecord;
import com.zidio.nexushr.service.ExcelPayrollService;
import com.zidio.nexushr.service.PayrollPdfService;
import com.zidio.nexushr.service.PayrollService;
import com.zidio.nexushr.service.email.ResendEmailService;
import com.zidio.nexushr.web.dto.PayrollAutoComponentsResponse;
import com.zidio.nexushr.web.dto.PayrollRequest;
import com.zidio.nexushr.web.dto.PayrollEditRequest;
import com.zidio.nexushr.web.dto.PayrollResponse;
import com.zidio.nexushr.web.dto.PayslipResponse;
import com.zidio.nexushr.service.AttendanceService;
import com.zidio.nexushr.web.dto.AttendanceImportResponse;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import com.zidio.nexushr.security.AuthorizationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.zidio.nexushr.domain.Employee;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/payroll")
public class PayrollController {

    private final PayrollService payrollService;
    private final PayrollPdfService payrollPdfService;
    private final ResendEmailService resendEmailService;
    private final ExcelPayrollService excelPayrollService;
    private final AttendanceService attendanceService;
    private final AuthorizationService authorizationService;

    public PayrollController(
            PayrollService payrollService,
            PayrollPdfService payrollPdfService,
            ResendEmailService resendEmailService,
            ExcelPayrollService excelPayrollService,
            @Lazy AttendanceService attendanceService,
            AuthorizationService authorizationService) {

        this.payrollService = payrollService;
        this.payrollPdfService = payrollPdfService;
        this.resendEmailService = resendEmailService;
        this.excelPayrollService = excelPayrollService;
        this.attendanceService = attendanceService;
        this.authorizationService = authorizationService;
    }

    @GetMapping
    public List<PayrollResponse> list(Authentication authentication) {

        return payrollService.findAll()
                .stream()
                .filter(record -> record.getEmployee() != null
                        && authorizationService.canViewPayrollEmployee(
                                record.getEmployee().getId(), authentication))
                .map(PayrollResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("@authorizationService.canAccessPayroll(#id, authentication)")
    public PayrollResponse getById(@PathVariable Long id) {

        return PayrollResponse.from(
                payrollService.findById(id)
        );
    }

    @GetMapping("/employee/{employeeId}")
    @PreAuthorize(
            "@authorizationService.canViewPayrollEmployee(#employeeId, authentication)"
    )
    public List<PayrollResponse> listByEmployee(
            @PathVariable Long employeeId) {

        return payrollService.findByEmployee(employeeId)
                .stream()
                .map(PayrollResponse::from)
                .toList();
    }

    @GetMapping("/{id}/payslip")
    @PreAuthorize(
            "@authorizationService.canAccessPayroll(#id, authentication)"
    )
    public PayslipResponse payslip(@PathVariable Long id) {

        return payrollService.getPayslip(id);
    }

        @GetMapping("/auto-components")
        @PreAuthorize("hasAnyRole('HR','ADMIN','SUPER_ADMIN')")
        public PayrollAutoComponentsResponse autoComponents(
                        @RequestParam Long employeeId,
                        @RequestParam String payMonth,
                        Authentication authentication) {
                if (!authorizationService.canSeeEmployeeId(employeeId, authentication)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found");
                }

                return payrollService.autoComponents(employeeId, payMonth);
        }

    @GetMapping("/{id}/payslip/pdf")
    @PreAuthorize(
            "@authorizationService.canAccessPayroll(#id, authentication)"
    )
    public ResponseEntity<byte[]> payslipPdf(
            @PathVariable Long id) {

        PayrollRecord payroll =
                payrollService.findById(id);

        byte[] pdf =
                payrollPdfService.generatePayslip(payroll);

        String employeeCode =
                payroll.getEmployee().getEmployeeCode();

        String payMonth =
                payroll.getPayMonth();

        String filename = payslipFileName(payroll, employeeCode, payMonth);

        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + filename + "\""
                )
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @PostMapping("/{id}/payslip/email")
    @PreAuthorize("hasAnyRole('HR','ADMIN','SUPER_ADMIN')")
    public ResponseEntity<String> emailPayslip(
            @PathVariable Long id) {

        PayrollRecord payroll =
                payrollService.findById(id);

        if (payroll.getEmployee() == null) {
            throw new IllegalStateException(
                    "Employee is not associated with this payroll record."
            );
        }

        String employeeEmail =
                payroll.getEmployee().getEmail();

        if (employeeEmail == null || employeeEmail.isBlank()) {
            throw new IllegalStateException(
                    "Employee email is not configured."
            );
        }

        byte[] pdf =
                payrollPdfService.generatePayslip(payroll);

        String employeeCode =
                payroll.getEmployee().getEmployeeCode();

        String payMonth =
                payroll.getPayMonth();

        String filename = payslipFileName(payroll, employeeCode, payMonth);

        String employeeName =
                payroll.getEmployee().getFullName();

        String companyName = companyLabel(payroll);

        String subject =
                companyName + " Payslip - " + payMonth;

        String html =
                "<div style=\"font-family:Arial,sans-serif;line-height:1.6;\">"
                        + "<h2>" + escapeHtml(companyName) + " Payslip</h2>"
                        + "<p>Hello "
                        + escapeHtml(employeeName)
                        + ",</p>"
                        + "<p>Your "
                        + escapeHtml(companyName)
                        + " payslip for <strong>"
                        + escapeHtml(payMonth)
                        + "</strong> is attached. This email is only for you.</p>"
                        + "<p>Employee Code: <strong>"
                        + escapeHtml(employeeCode)
                        + "</strong></p>"
                        + "<p>Regards,<br>"
                        + escapeHtml(companyName)
                        + " HR</p>"
                        + "</div>";

        try {
            resendEmailService.sendHtmlEmailWithPdf(
                    employeeEmail,
                    subject,
                    html,
                    pdf,
                    filename
            );

            return ResponseEntity.ok(
                    "Payslip emailed to this employee only."
            );

        } catch (HttpClientErrorException.Forbidden ex) {

            return ResponseEntity
                    .status(403)
                    .body(
                            "Payslip email could not be sent. "
                                    + "Resend is currently in testing mode and "
                                    + "only allows emails to the Resend account email. "
                                    + "Verify a sending domain in Resend to email employees."
                    );

        } catch (HttpClientErrorException ex) {

            return ResponseEntity
                    .status(ex.getStatusCode())
                    .body(
                            "Payslip email could not be sent: "
                                    + ex.getResponseBodyAsString()
                    );
        }
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('HR','ADMIN','SUPER_ADMIN')")
    public PayrollResponse create(
            @RequestBody PayrollRequest request,
            Authentication authentication) {
        if (request == null || !authorizationService.canSeeEmployeeId(request.getEmployeeId(), authentication)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found");
        }

        return PayrollResponse.from(
                payrollService.create(request)
        );
    }

    @PostMapping("/{id}")
    @PreAuthorize("hasAnyRole('HR','ADMIN','SUPER_ADMIN') and @authorizationService.canAccessPayroll(#id, authentication)")
    public PayrollResponse updateManual(
            @PathVariable Long id,
            @RequestBody PayrollEditRequest request) {

        return PayrollResponse.from(
                payrollService.updateManual(id, request)
        );
    }
    @PostMapping("/{id}/mark-paid")
    @PreAuthorize("@authorizationService.canAccessPayroll(#id, authentication)")
    public PayrollResponse markPaid(
            @PathVariable Long id) {

        return PayrollResponse.from(
                payrollService.markPaid(id)
        );
    }

    /**
     * Import salaries from a multi-sheet salary Excel workbook.
     * Calculates earned salary based on actual working hours/days,
     * syncs attendance records, and sends email notifications to employees.
     *
     * <p>POST /api/v1/payroll/import-excel
     * <p>Required role: HR, ADMIN, or MANAGER
     */
    @GetMapping(value = "/sample-attendance", produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    @PreAuthorize("hasAnyRole('HR','ADMIN','MANAGER')")
    public ResponseEntity<byte[]> sampleAttendance() {
        byte[] workbook = attendanceService.sampleAttendanceWorkbook();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"nexushr-sample-attendance.xlsx\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(workbook);
    }

    @PostMapping("/generate-from-attendance")
    @PreAuthorize("hasAnyRole('HR','ADMIN','SUPER_ADMIN')")
    public Map<String, Object> generateFromAttendance(
            @RequestParam String payMonth,
            @RequestParam(required = false) String companyCode,
            Authentication authentication) {

        if (payMonth == null || payMonth.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "payMonth is required (YYYY-MM)");
        }
        if (!authorizationService.seesAllCompanies(authentication)) {
            companyCode = authorizationService.ownCompanyCode(authentication);
        }
        int employees = attendanceService.generatePayrollFromAttendance(payMonth, companyCode);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("payMonth", payMonth);
        body.put("employees", employees);
        body.put("message", employees == 0
                ? "No salary records were generated. Save an annual CTC for employees with attendance, then calculate again."
                : "Salary records saved from recorded working hours for " + employees + " employee(s).");
        return body;
    }

    @PostMapping(value = "/import-excel", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('HR','ADMIN','SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> importExcel(
            @RequestParam("file") MultipartFile file,
            @RequestParam("payMonth") String payMonth,
            @RequestParam(name = "email", defaultValue = "false") boolean email) {

        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Excel file is required");
        }

        if (payMonth == null || payMonth.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "payMonth is required (YYYY-MM)");
        }

        Path tempPath = null;
        try {
            tempPath = Files.createTempFile("nexushr_pay_", ".xlsx");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, tempPath, StandardCopyOption.REPLACE_EXISTING);
            }

            // A standard attendance sheet is not a multi-sheet salary workbook.
            if (!attendanceService.isSalaryWorkbook(tempPath)) {
                AttendanceImportResponse attResult = attendanceService.importMonthlyExcel(file, payMonth);
                return ResponseEntity.ok(Map.of(
                        "payMonth", payMonth,
                        "imported", attResult.importedCount(),
                        "updated", attResult.updatedCount(),
                        "skipped", attResult.skippedCount(),
                        "total", attResult.totalRows(),
                        "errors", attResult.errors(),
                        "message", "Attendance data processed (" + attResult.importedCount() + " new, "
                                + attResult.updatedCount() + " updated) and monthly salaries calculated."
                ));
            }

            List<PayrollRecord> imported = excelPayrollService.importPayroll(tempPath, payMonth, email);
            ExcelPayrollService.SalaryEmailReport emails = excelPayrollService.lastEmailReport();
            List<Map<String, Object>> employees = new ArrayList<>();
            for (PayrollRecord record : imported) {
                Employee employee = record.getEmployee();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("employeeCode", employee == null || employee.getEmployeeCode() == null ? "" : employee.getEmployeeCode());
                row.put("fullName", employee == null || employee.getFullName() == null ? "" : employee.getFullName());
                row.put("grossSalary", record.getGrossSalary() == null ? BigDecimal.ZERO : record.getGrossSalary());
                row.put("netSalary", record.getNetSalary() == null ? BigDecimal.ZERO : record.getNetSalary());
                employees.add(row);
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("payMonth", payMonth);
            body.put("imported", imported.size());
            body.put("employees", employees);
            body.put("emailsSent", emails.sent());
            body.put("emailsFailed", emails.failed());
            body.put("emailErrors", emails.errors());
            String emailNote = !email
                    ? "Payslips were not emailed."
                    : emails.failed() == 0
                    ? "Email sent to " + emails.sent() + " employee(s)."
                    : "Email sent to " + emails.sent() + " and failed for " + emails.failed()
                    + ". " + String.join("; ", emails.errors());
            body.put("message", "Salary imported for " + imported.size() + " employee(s). " + emailNote);
            return ResponseEntity.ok(body);
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unable to read the Excel file.");
        } finally {
            if (tempPath != null) {
                try {
                    Files.deleteIfExists(tempPath);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private String payslipFileName(
            PayrollRecord payroll,
            String employeeCode,
            String payMonth) {

        String code = "CYOND";
        if (payroll.getEmployee() != null
                && payroll.getEmployee().getCompany() != null
                && payroll.getEmployee().getCompany().getCode() != null
                && !payroll.getEmployee().getCompany().getCode().isBlank()) {
            code = payroll.getEmployee().getCompany().getCode().trim();
        }

        String safeCode = code.replaceAll("[^A-Za-z0-9]+", "");
        String safeEmployee = employeeCode == null
                ? "employee"
                : employeeCode.replaceAll("[^A-Za-z0-9-]+", "");
        String safeMonth = payMonth == null
                ? "month"
                : payMonth.replaceAll("[^A-Za-z0-9-]+", "");

        return safeCode + "-Payslip-" + safeEmployee + "-" + safeMonth + ".pdf";
    }

    private String companyLabel(PayrollRecord payroll) {
        if (payroll.getEmployee() != null
                && payroll.getEmployee().getCompany() != null) {
            String name = payroll.getEmployee().getCompany().getName();
            if (name != null && !name.isBlank()) {
                return name.trim();
            }
            String code = payroll.getEmployee().getCompany().getCode();
            if (code != null && code.equalsIgnoreCase("GORLE")) {
                return "Gorle Group";
            }
        }
        return "CYOND";
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}

