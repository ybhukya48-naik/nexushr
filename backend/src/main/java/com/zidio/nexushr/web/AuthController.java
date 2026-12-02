package com.zidio.nexushr.web;

import com.zidio.nexushr.domain.Company;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.GenderType;
import com.zidio.nexushr.domain.RoleType;
import com.zidio.nexushr.repository.CompanyRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.security.JwtTokenService;
import com.zidio.nexushr.service.EmployeeService;
import com.zidio.nexushr.service.ExcelPayrollService;
import com.zidio.nexushr.service.email.ResendEmailService;
import com.zidio.nexushr.web.dto.AuthDtos;
import com.zidio.nexushr.web.dto.RegisterRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final JwtTokenService jwtTokenService;
    private final EmployeeRepository employeeRepository;
    private final CompanyRepository companyRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmployeeService employeeService;
    private final ResendEmailService resendEmailService;

    @Value("${app.auth.demo-users-enabled:false}")
    private boolean demoUsersEnabled;

    public AuthController(
            JwtTokenService jwtTokenService,
            EmployeeRepository employeeRepository,
            CompanyRepository companyRepository,
            PasswordEncoder passwordEncoder,
            EmployeeService employeeService,
            ResendEmailService resendEmailService) {

        this.jwtTokenService = jwtTokenService;
        this.employeeRepository = employeeRepository;
        this.companyRepository = companyRepository;
        this.passwordEncoder = passwordEncoder;
        this.employeeService = employeeService;
        this.resendEmailService = resendEmailService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(
            @RequestBody RegisterRequest request) {

        if (request == null ||
                request.getFullName() == null ||
                request.getFullName().isBlank() ||
                request.getPassword() == null ||
                request.getPassword().isBlank()) {

            return ResponseEntity.badRequest()
                    .body(Map.of("message",
                            "Full name and password are required"));
        }

        String fullName = request.getFullName().trim();
        String email = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase();
        String phone = request.getPhone() == null ? "" : request.getPhone().trim();
        String phoneDigits = phoneKey(phone);
        String employeeCode = request.getEmployeeCode() == null
                ? ""
                : request.getEmployeeCode().trim();
        String password = request.getPassword();

        if (email.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Enter your email address"));
        }

        if (!email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$")) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Please enter a valid email address"));
        }

        if (!phone.isBlank() && phoneDigits.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Enter a 10-digit phone number"));
        }

        if (password.length() < 8) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message",
                            "Password must contain at least 8 characters"));
        }

        Employee byCode = employeeCode.isBlank()
                ? null
                : employeeRepository.findByEmployeeCodeIgnoreCase(employeeCode).orElse(null);
        Employee byEmail = employeeRepository.findByEmailIgnoreCase(email).orElse(null);
        if (byCode != null && byEmail != null && !byCode.getId().equals(byEmail.getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "That email belongs to a different employee code"));
        }
        Employee existing = byCode != null ? byCode : byEmail;
        if (existing != null) {
            return saveOwnCredentials(existing, fullName, email, phone, password);
        }

        // Public self-serve signup can only finish an existing staff row.
        // New people must be added by HR/Admin first.
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("message",
                        "No staff record matches that email or employee code. Ask HR to add you first, then create your profile."));
    }

    private ResponseEntity<?> saveOwnCredentials(
            Employee existing,
            String fullName,
            String email,
            String phone,
            String password) {
        if (!passwordUnset(existing)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message",
                            "This profile already has a password. Sign in with your own email or employee code."));
        }
        Employee emailOwner = employeeRepository.findByEmailIgnoreCase(email).orElse(null);
        if (emailOwner != null && existing.getId() != null && !existing.getId().equals(emailOwner.getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "That email belongs to a different employee"));
        }
        existing.setFullName(fullName);
        existing.setEmail(email);
        existing.setPassword(passwordEncoder.encode(password));
        existing.setProfileCompleted(true);
        existing.setPasswordChangeRequired(false);
        if (!phone.isBlank()) {
            existing.setPhone(phone.trim());
        }
        Employee saved = employeeRepository.save(existing);
        return ResponseEntity.ok(profileBody(
                "Your email is saved. Sign in with this email and the same password.",
                saved));
    }

    private static Map<String, String> profileBody(String message, Employee employee) {
        return Map.of(
                "message", message,
                "employeeCode", employee.getEmployeeCode() == null ? "" : employee.getEmployeeCode(),
                "email", employee.getEmail() == null ? "" : employee.getEmail()
        );
    }

    private static boolean passwordUnset(Employee employee) {
        String hash = employee.getPassword();
        return hash == null
                || hash.isBlank()
                || ExcelPayrollService.UNSET_PASSWORD_HASH.equals(hash);
    }

    private static String phoneKey(String value) {
        if (value == null) {
            return "";
        }
        String digits = value.replaceAll("\\D", "");
        if (digits.length() > 10) {
            digits = digits.substring(digits.length() - 10);
        }
        return digits.length() == 10 ? digits : "";
    }

    private String generateEmployeeCode() {

        String employeeCode;

        do {
            employeeCode = "E" +
                    String.format("%04d",
                            (int) (Math.random() * 10000));
        } while (employeeRepository.existsByEmployeeCode(employeeCode));

        return employeeCode;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @RequestBody AuthDtos.LoginRequest request,
            HttpServletRequest httpRequest,
            @RequestHeader(value = "X-NexusHR-Client", required = false) String client) {

        boolean siteCheckIn = "site".equalsIgnoreCase(client);
        if (!siteCheckIn && !WindowsAttendanceClient.allowed(httpRequest.getHeader("User-Agent"))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "message",
                    "Sign in works on a Windows or Mac computer. A phone cannot sign in."
            ));
        }

        if (request == null ||
                request.username() == null ||
                request.username().isBlank() ||
                request.password() == null ||
                request.password().isBlank()) {

            return ResponseEntity.badRequest().build();
        }

        String normalizedUsername = request.username().trim();

        // Demo users are development/test accounts only.
        // Override DEMO_USERS_ENABLED=false in production for strict auth.
        if (demoUsersEnabled) {

            String demoRole = switch (normalizedUsername.toLowerCase()) {
                case "admin" -> "ADMIN";
                case "hr" -> "HR";
                case "manager" -> "MANAGER";
                case "employee" -> "EMPLOYEE";
                default -> null;
            };

            if (demoRole != null) {

                String token = jwtTokenService.generate(
                        normalizedUsername,
                        Map.of("role", demoRole)
                );

                return ResponseEntity.ok(
                        new AuthDtos.LoginResponse(
                                token,
                                demoRole,
                                normalizedUsername,
                                false,
                                true
                        )
                );
            }
        }

        try {
            List<Object[]> rows = employeeRepository.findLoginMatches(normalizedUsername);
            for (Object[] row : rows) {
                String life = text(row, 5);
                if (!isActiveFlag(row.length > 4 ? row[4] : null)
                        || "OFFBOARDED".equalsIgnoreCase(life)
                        || "OFFBOARDING".equalsIgnoreCase(life)) {
                    continue;
                }
                String storedHash = text(row, 1);
                if (storedHash == null
                        || storedHash.isBlank()
                        || ExcelPayrollService.UNSET_PASSWORD_HASH.equals(storedHash)) {
                    continue;
                }
                if (!passwordMatches(request.password(), storedHash)) {
                    continue;
                }

                String email = text(row, 0);
                if (email == null || email.isBlank()) {
                    email = normalizedUsername.toLowerCase();
                }
                String role = text(row, 3);
                if (role == null || role.isBlank()) {
                    role = RoleType.EMPLOYEE.name();
                }
                String name = text(row, 6);
                if (name == null || name.isBlank()) {
                    name = email;
                }
                String identifierError = signInIdentifierError(text(row, 7), text(row, 2), normalizedUsername, role);
                if (identifierError != null) {
                    return ResponseEntity.status(401).body(Map.of("message", identifierError));
                }

                String token = jwtTokenService.generate(email, loginClaims(role, row.length > 10 ? row[10] : null));
                boolean mustChange = isActiveFlag(row.length > 8 ? row[8] : null);
                boolean profileDone = row.length <= 9 || isActiveFlag(row[9]);
                return ResponseEntity.ok(new AuthDtos.LoginResponse(token, role, name, mustChange, profileDone));
            }

            return ResponseEntity.status(401).body(Map.of("message", "Username or password might be incorrect."));
        } catch (Exception ex) {
            log.error("LOGIN_FAILED", ex);
            return ResponseEntity.status(401).body(Map.of(
                    "message",
                    "Sign-in could not check this account. Use the employee email and the new password."
            ));
        }
    }

    static String signInIdentifierError(String companyCode, String employeeCode, String typed, String role) {
        String value = typed == null ? "" : typed.trim();
        boolean email = value.contains("@");
        boolean code = employeeCode != null && employeeCode.equalsIgnoreCase(value);
        boolean privileged = "SUPER_ADMIN".equalsIgnoreCase(role)
                || "ADMIN".equalsIgnoreCase(role)
                || "HR".equalsIgnoreCase(role);
        if (privileged) {
            if (email || code) {
                return null;
            }
            return "Use the saved email or employee code for this management account.";
        }
        return email ? null : "Employees and managers sign in with their email address.";
    }

    private static Map<String, Object> loginClaims(String role, Object employeeId) {
        Long id = toLong(employeeId);
        if (id == null) {
            return Map.of("role", role);
        }
        return Map.of("role", role, "employeeId", id);
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private boolean passwordMatches(String rawPassword, String storedHash) {
        if (storedHash == null || storedHash.isBlank()) {
            return false;
        }
        if (ExcelPayrollService.UNSET_PASSWORD_HASH.equals(storedHash)) {
            return false;
        }
        try {
            return passwordEncoder.matches(rawPassword, storedHash);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static String text(Object[] row, int index) {
        if (row == null || index >= row.length || row[index] == null) {
            return null;
        }
        String value = row[index].toString().trim();
        return value.isEmpty() ? null : value;
    }

    private static boolean isActiveFlag(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof Boolean active) {
            return active;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        String text = value.toString().trim();
        return !text.equalsIgnoreCase("false")
                && !text.equalsIgnoreCase("f")
                && !text.equals("0");
    }

    @PostMapping("/set-password")
    public ResponseEntity<?> setPassword(@RequestBody AuthDtos.SetPasswordRequest request) {
        try {
            if (request == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Email and password are required"));
            }
            employeeService.setPasswordFromLogin(
                    request.email(),
                    request.currentPassword(),
                    request.newPassword());
            return ResponseEntity.ok(Map.of(
                    "message", "Password saved. Sign in with the new password."
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody AuthDtos.ResetPasswordRequest request) {
        try {
            String email = request == null ? "" : request.email();
            Employee employee = employeeService.findAccountForPasswordHelp(email);
            employeeService.requirePasswordMayChange(employee);
            String temporary = employeeService.newSignInPassword();
            boolean gorle = employee.getCompany() != null
                    && "GORLE".equalsIgnoreCase(employee.getCompany().getCode());
            String body = """
                    Your NexusHR password was reset.

                    Sign in with your saved employee email and the password below. The site will then ask you to set a new password.

                    Password: %s

                    Sign in: %s
                    """.formatted(temporary, signInLink(employee.getRoleType(), gorle));
            try {
                String sent = resendEmailService.sendTextEmail(
                        employee.getEmail(),
                        "Your NexusHR sign-in password",
                        body);
                if ("skipped".equals(sent)) {
                    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                            "message", "Password email is not set up yet."
                    ));
                }
            } catch (RestClientResponseException ex) {
                log.error("PASSWORD_EMAIL_FAILED status={}", ex.getStatusCode().value());
                String detail = ex.getResponseBodyAsString();
                String message = detail != null && (detail.contains("testing") || detail.contains("domain"))
                        ? "The password email could not be sent yet. The mail service still needs the company domain verified."
                        : "The password email could not be sent. Try again.";
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("message", message));
            } catch (RuntimeException ex) {
                log.error("PASSWORD_EMAIL_FAILED", ex);
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                        "message", "The password email could not be sent. Try again."
                ));
            }
            employeeService.storeEmailedPassword(employee.getId(), temporary);
            return ResponseEntity.ok(Map.of(
                    "message", "A new sign-in password was sent to " + employee.getEmail() + ". Use it to sign in with this email.",
                    "email", employee.getEmail(),
                    "employeeCode", employee.getEmployeeCode() == null ? "" : employee.getEmployeeCode()
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    private static String signInLink(RoleType role, boolean gorle) {
        String host = gorle ? "https://hr.gorlegroup.com" : "https://hr.cyond.com";
        if (role == RoleType.ADMIN || role == RoleType.SUPER_ADMIN) {
            return host + "/admin-login";
        }
        if (role == RoleType.HR) {
            return host + "/login";
        }
        if (role == RoleType.MANAGER) {
            return host + "/manager-login";
        }
        return host + "/employee-login";
    }

    @PostMapping("/create-password")
    public ResponseEntity<?> createPassword(
            @RequestBody AuthDtos.CreatePasswordRequest request) {

        try {
            if (request == null ||
                    request.email() == null ||
                    request.email().isBlank() ||
                    request.password() == null ||
                    request.password().isBlank()) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Email and password are required"));
            }

            String email = request.email().trim().toLowerCase();
            String password = request.password();

            if (!email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$")) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Please enter a valid email address"));
            }

            if (password.length() < 8) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Password must contain at least 8 characters"));
            }

            Employee existing = employeeRepository.findByEmailIgnoreCase(email).orElse(null);
            if (existing == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message",
                                "No employee account uses this email"));
            }

            RoleType role = existing.getRoleType();
            if (role == RoleType.ADMIN || role == RoleType.HR || role == RoleType.SUPER_ADMIN) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("message",
                                "Use Create your profile with your employee code and your own email."));
            }

            // Never overwrite an already-set password from this public endpoint.
            if (!passwordUnset(existing)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("message",
                                "This profile already has a password. Sign in, or use Forgot password."));
            }

            existing.setPassword(passwordEncoder.encode(password));
            existing.setProfileCompleted(true);
            existing.setPasswordChangeRequired(false);
            employeeRepository.save(existing);
            return ResponseEntity.ok(Map.of(
                    "message", "Password created. Sign in with this email and the new password.",
                    "email", email
            ));
        } catch (Exception ex) {
            log.error("CREATE_PASSWORD_FAILED", ex);
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message",
                            "Could not save the new password. Use the email and password already saved on the employee, or ask HR."));
        }
    }

    @PostMapping("/logout")
    public Map<String, String> logout() {
        return Map.of(
                "status", "ok",
                "attendance", "kept");
    }
}

