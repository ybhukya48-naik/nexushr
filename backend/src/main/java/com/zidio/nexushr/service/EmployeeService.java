package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.Company;
import com.zidio.nexushr.domain.RoleType;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.CompanyRepository;
import com.zidio.nexushr.service.email.ResendEmailService;
import com.zidio.nexushr.web.dto.EmployeeRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.List;

@Service
@Transactional
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final CompanyRepository companyRepository;
    private final PasswordEncoder passwordEncoder;
    private final ResendEmailService resendEmailService;
    @PersistenceContext
    private EntityManager entityManager;

    public EmployeeService(
            EmployeeRepository employeeRepository,
            CompanyRepository companyRepository,
            PasswordEncoder passwordEncoder,
            ResendEmailService resendEmailService) {
        this.employeeRepository = employeeRepository;
        this.companyRepository = companyRepository;
        this.passwordEncoder = passwordEncoder;
        this.resendEmailService = resendEmailService;
    }

    public List<Employee> findAll() {
        return employeeRepository.findAll();
    }

    public List<Employee> findDirectReports(Long managerId) {
        return employeeRepository.findByReportingManagerIdAndActiveTrue(managerId);
    }

    private void applyAnnualCtc(Employee employee, BigDecimal annualCtc) {
        if (annualCtc != null) {
            if (annualCtc.signum() <= 0 || annualCtc.scale() > 2 || annualCtc.precision() - annualCtc.scale() > 17) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Annual CTC must be positive, with at most 17 integer digits and two decimal places");
            }
            employee.setAnnualCtc(annualCtc);
        }
    }

    public Employee findById(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Employee not found with id: " + id
                        ));
    }

    public Employee create(EmployeeRequest request) {

        String requestedCode = request.getCompanyCode();
        final String companyCode = (requestedCode == null || requestedCode.isBlank())
                ? "CYOND" : requestedCode;

        Company company = companyRepository.findByCodeIgnoreCase(companyCode)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown company: " + companyCode
                ));
        if (employeeRepository.existsByEmployeeCode(
                request.getEmployeeCode())) {
            throw new IllegalArgumentException(
                    "Employee code already exists: " + request.getEmployeeCode()
            );
        }

        if (employeeRepository.existsByEmail(
                request.getEmail())) {
            throw new IllegalArgumentException(
                    "Employee email already exists: " + request.getEmail()
            );
        }

        boolean starter = Boolean.TRUE.equals(request.getStarterAccount());
        String email = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase();
        if (starter && !email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
            throw new IllegalArgumentException("Enter a valid employee email address");
        }

        Employee employee = new Employee();
        employee.setCompany(company);
        employee.setEmployeeCode(request.getEmployeeCode());
        employee.setFullName(starter && (request.getFullName() == null || request.getFullName().isBlank())
                ? request.getEmployeeCode()
                : request.getFullName());
        employee.setEmail(email.isBlank() ? request.getEmail() : email);
        employee.setPhone(request.getPhone());
        employee.setAccountNumber(request.getAccountNumber());
        String temporaryPassword = starter ? newSignInPassword() : null;
        String rawPassword = starter ? temporaryPassword : request.getPassword();
        employee.setPassword(
                rawPassword == null || rawPassword.isBlank()
                        ? ExcelPayrollService.UNSET_PASSWORD_HASH
                        : passwordEncoder.encode(rawPassword)
        );
        if (starter) {
            employee.setPasswordChangeRequired(true);
            employee.setProfileCompleted(false);
            if (request.getDepartment() == null || request.getDepartment().isBlank()) {
                employee.setDepartment(request.getDesignation());
            }
            if (request.getJoiningDate() == null) {
                employee.setJoiningDate(LocalDate.now());
            }
            if (request.getBaseSalary() == null) {
                employee.setBaseSalary(BigDecimal.ZERO);
            }
            if (request.getRoleType() == null) {
                employee.setRoleType(RoleType.EMPLOYEE);
            }
        }
        if (request.getRoleType() != null) {
            employee.setRoleType(request.getRoleType());
        }
        if (request.getDepartment() != null && !request.getDepartment().isBlank()) {
            employee.setDepartment(request.getDepartment());
        }
        employee.setDesignation(request.getDesignation());
        if (request.getJoiningDate() != null) {
            employee.setJoiningDate(request.getJoiningDate());
        }
        if (request.getBaseSalary() != null) {
            employee.setBaseSalary(request.getBaseSalary());
        }
        applyAnnualCtc(employee, request.getAnnualCtc());

        employee.setActive(true);
        employee.setLifecycleStatus(
                EmployeeLifecycleStatus.ACTIVE
        );
        if (request.getSiteVisitor() != null) {
            employee.setSiteVisitor(request.getSiteVisitor());
        }
        if (request.getTeam() != null) {
            employee.setTeam(request.getTeam().trim().isEmpty() ? null : request.getTeam().trim());
        }

        if (request.getReportingManagerId() != null) {
            Employee manager = validateReportingManager(employee, request.getReportingManagerId());
            employee.setReportingManagerId(manager.getId());
        }

        Employee savedEmployee = employeeRepository.save(employee);

        if (starter) {
            boolean gorle = savedEmployee.getCompany() != null
                    && "GORLE".equalsIgnoreCase(savedEmployee.getCompany().getCode());

            String host = gorle
                    ? "https://hr.gorlegroup.com"
                    : "https://hr.cyond.com";

            String signInPath;
            if (savedEmployee.getRoleType() == RoleType.ADMIN
                    || savedEmployee.getRoleType() == RoleType.SUPER_ADMIN) {
                signInPath = "/admin-login";
            } else if (savedEmployee.getRoleType() == RoleType.HR) {
                signInPath = "/login";
            } else if (savedEmployee.getRoleType() == RoleType.MANAGER) {
                signInPath = "/manager-login";
            } else {
                signInPath = "/employee-login";
            }

            String emailBody = """
                    Welcome to NexusHR.

                    Your account has been created.

                    Name: %s
                    Employee Code: %s
                    Login Email: %s

                    Temporary Password: %s

                    Sign in: %s

                    After signing in, you must create your own new password.
                    Please keep your password confidential.
                    """.formatted(
                    savedEmployee.getFullName(),
                    savedEmployee.getEmployeeCode(),
                    savedEmployee.getEmail(),
                    temporaryPassword,
                    host + signInPath
            );

            try {
                String emailResult = resendEmailService.sendTextEmail(
                        savedEmployee.getEmail(),
                        "Your NexusHR account and temporary password",
                        emailBody
                );

                if ("skipped".equals(emailResult)) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_GATEWAY,
                            "Account creation cancelled: email service is not configured."
                    );
                }
            } catch (ResponseStatusException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Account creation cancelled because the temporary password email could not be sent.",
                        ex
                );
            }
        }

        return savedEmployee;
    }

    public Employee update(
            Long id,
            EmployeeRequest request) {

        Employee employee = findById(id);
        boolean fixedManagementAccount = isFixedManagementAccount(employee);
        if (fixedManagementAccount
                && (request.getEmployeeCode() != null && !request.getEmployeeCode().isBlank()
                    && !request.getEmployeeCode().equalsIgnoreCase(employee.getEmployeeCode())
                || request.getEmail() != null && !request.getEmail().isBlank()
                    && !request.getEmail().equalsIgnoreCase(employee.getEmail())
                || request.getRoleType() != null && request.getRoleType() != employee.getRoleType())) {
            throw new IllegalArgumentException("This management login identity is fixed and cannot be changed.");
        }
        if (fixedManagementAccount && request.getPassword() != null && !request.getPassword().isBlank()) {
            requirePasswordMayChange(employee);
        }

        boolean companyChanged = request.getCompanyCode() != null && !request.getCompanyCode().isBlank()
                && (employee.getCompany() == null
                || !request.getCompanyCode().equalsIgnoreCase(employee.getCompany().getCode()));
        if (request.getCompanyCode() != null && !request.getCompanyCode().isBlank()) {
            Company company = companyRepository.findByCodeIgnoreCase(request.getCompanyCode())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Unknown company: " + request.getCompanyCode()
                    ));

            employee.setCompany(company);
        }
        if (request.getEmployeeCode() != null
                && !request.getEmployeeCode().isBlank()) {
            employee.setEmployeeCode(
                    request.getEmployeeCode()
            );
        }

        if (request.getFullName() != null
                && !request.getFullName().isBlank()) {
            employee.setFullName(
                    request.getFullName()
            );
        }

        if (request.getEmail() != null
                && !request.getEmail().isBlank()) {
            employee.setEmail(
                    request.getEmail()
            );
        }

        if (request.getPhone() != null) {
            employee.setPhone(
                    request.getPhone()
            );
        }

        if (request.getAccountNumber() != null) {
            employee.setAccountNumber(
                    request.getAccountNumber()
            );
        }

        if (request.getRoleType() != null) {
            employee.setRoleType(
                    request.getRoleType()
            );
        }

        if (request.getDepartment() != null
                && !request.getDepartment().isBlank()) {
            employee.setDepartment(
                    request.getDepartment()
            );
        }

        if (request.getDesignation() != null
                && !request.getDesignation().isBlank()) {
            employee.setDesignation(
                    request.getDesignation()
            );
        }

        if (request.getJoiningDate() != null) {
            employee.setJoiningDate(
                    request.getJoiningDate()
            );
        }

        if (request.getBaseSalary() != null) {
            employee.setBaseSalary(
                    request.getBaseSalary()
            );
        }
        applyAnnualCtc(employee, request.getAnnualCtc());

        if (request.getActive() != null) {
            employee.setActive(
                    request.getActive()
            );
        }

        if (request.getSiteVisitor() != null) {
            employee.setSiteVisitor(request.getSiteVisitor());
        }

        if (request.getReportingManagerId() != null) {
            Long managerId = request.getReportingManagerId();
            if (managerId == 0) {
                employee.setReportingManagerId(null);
            } else {
                try {
                    validateReportingManager(employee, managerId);
                } catch (IllegalArgumentException ex) {
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
                }
                employee.setReportingManagerId(managerId);
            }
        } else if (companyChanged && employee.getReportingManagerId() != null) {
            try {
                validateReportingManager(employee, employee.getReportingManagerId());
            } catch (IllegalArgumentException ex) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Select a reporting manager in the new company or clear the assignment", ex);
            }
        }

        if (request.getTeam() != null) {
            employee.setTeam(request.getTeam().trim().isEmpty() ? null : request.getTeam().trim());
        }

        if (request.getPassword() != null
                && !request.getPassword().isBlank()) {
            employee.setPassword(
                    passwordEncoder.encode(
                            request.getPassword()
                    )
            );
        }

        if (request.getCompanyCode() != null && !request.getCompanyCode().isBlank()) {
            Company company = companyRepository.findByCodeIgnoreCase(request.getCompanyCode())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Unknown company: " + request.getCompanyCode()
                    ));
            employee.setCompany(company);
        }

        return employeeRepository.save(employee);
    }

    public Employee setSiteVisitor(Long id, boolean siteVisitor) {
        Employee employee = findById(id);
        employee.setSiteVisitor(siteVisitor);
        return employeeRepository.save(employee);
    }

    public Employee setRole(Long id, RoleType role) {
        Employee employee = findById(id);
        employee.setRoleType(role);
        return employeeRepository.save(employee);
    }

    public Employee setReportingManager(Long id, Long managerId) {
        Employee employee = findById(id);
        if (managerId != null) {
            validateReportingManager(employee, managerId);
        }
        employee.setReportingManagerId(managerId);
        return employeeRepository.save(employee);
    }

    private Employee validateReportingManager(Employee employee, Long managerId) {
        Employee manager = findById(managerId);
        if (managerId.equals(employee.getId()) || !manager.isActive()
                || manager.getRoleType() != RoleType.MANAGER || manager.getCompany() == null
                || employee.getCompany() == null
                || !manager.getCompany().getCode().equalsIgnoreCase(employee.getCompany().getCode())) {
            throw new IllegalArgumentException("Reporting manager must be another active manager in the same company");
        }
        return manager;
    }

    public Employee setActive(Long id, boolean active) {
        Employee employee = findById(id);
        employee.setActive(active);
        return employeeRepository.save(employee);
    }

    public Employee saveProfilePhoto(Long id, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Choose a profile picture");
        }
        if (bytes.length > 2 * 1024 * 1024) {
            throw new IllegalArgumentException("Profile picture must be 2 MB or smaller");
        }
        String type = contentType == null ? "" : contentType.toLowerCase();
        if (!type.equals("image/jpeg")
                && !type.equals("image/png")
                && !type.equals("image/webp")
                && !type.equals("image/gif")) {
            throw new IllegalArgumentException("Profile picture must be a JPEG, PNG, WEBP, or GIF");
        }
        Employee employee = findById(id);
        employee.setProfilePhoto(bytes);
        employee.setProfilePhotoType(type);
        return employeeRepository.save(employee);
    }

    public Employee clearProfilePhoto(Long id) {
        Employee employee = findById(id);
        employee.setProfilePhoto(null);
        employee.setProfilePhotoType(null);
        return employeeRepository.save(employee);
    }

    public Employee changeOwnPassword(Long id, String newPassword) {
        if (newPassword == null || newPassword.length() < 8) {
            throw new IllegalArgumentException("Password must contain at least 8 characters");
        }
        Employee employee = findById(id);
        requirePasswordMayChange(employee);
        employee.setPassword(passwordEncoder.encode(newPassword));
        employee.setPasswordChangeRequired(false);
        return employeeRepository.save(employee);
    }

    public Employee completeOwnProfile(Long id, String fullName, String phone, String email) {
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("Enter your name");
        }
        Employee employee = findById(id);
        employee.setFullName(fullName.trim());
        if (phone != null && !phone.isBlank()) {
            employee.setPhone(phone.trim());
        }
        if (email != null && !email.isBlank()) {
            if (isFixedManagementAccount(employee) && !email.equalsIgnoreCase(employee.getEmail())) {
                throw new IllegalArgumentException("This management login email is fixed and cannot be changed.");
            }
            String nextEmail = email.trim().toLowerCase();
            if (!nextEmail.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$")) {
                throw new IllegalArgumentException("Enter a valid email address");
            }
            employeeRepository.findByEmailIgnoreCase(nextEmail).ifPresent(other -> {
                if (!other.getId().equals(id)) {
                    throw new IllegalArgumentException("That email is already used");
                }
            });
            employee.setEmail(nextEmail);
        }
        employee.setProfileCompleted(true);
        return employeeRepository.save(employee);
    }

    public void resetPasswordAndEmail(Long id) {
        Employee employee = findById(id);
        requirePasswordMayChange(employee);

        if (employee.getEmail() == null || employee.getEmail().isBlank()) {
            throw new IllegalArgumentException("Employee email is not configured");
        }

        String temporary = newSignInPassword();
        boolean gorle = employee.getCompany() != null
                && "GORLE".equalsIgnoreCase(employee.getCompany().getCode());

        String host = gorle
                ? "https://hr.gorlegroup.com"
                : "https://hr.cyond.com";

        String signInPath;
        if (employee.getRoleType() == RoleType.ADMIN
                || employee.getRoleType() == RoleType.SUPER_ADMIN) {
            signInPath = "/admin-login";
        } else if (employee.getRoleType() == RoleType.HR) {
            signInPath = "/login";
        } else if (employee.getRoleType() == RoleType.MANAGER) {
            signInPath = "/manager-login";
        } else {
            signInPath = "/employee-login";
        }

        String emailBody = """
                Your NexusHR password has been reset.

                Login Email: %s
                Temporary Password: %s

                Sign in: %s

                After signing in, you must create your own new password.
                Please keep your password confidential.
                """.formatted(employee.getEmail(), temporary, host + signInPath);

        try {
            String result = resendEmailService.sendTextEmail(
                    employee.getEmail(),
                    "Your NexusHR temporary password",
                    emailBody
            );

            if ("skipped".equalsIgnoreCase(result)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Password reset cancelled because the email service is not configured."
                );
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Password reset cancelled because the temporary password email could not be sent.",
                    ex
            );
        }

        employee.setPassword(passwordEncoder.encode(temporary));
        employee.setPasswordChangeRequired(true);
        employeeRepository.save(employee);
    }

    public void setPasswordFromLogin(String email, String currentPassword, String newPassword) {
        Employee employee = findAccountForPasswordHelp(email);
        requirePasswordMayChange(employee);
        if (newPassword == null || newPassword.length() < 8) {
            throw new IllegalArgumentException("Password must contain at least 8 characters");
        }
        if (!currentPasswordMatches(employee, currentPassword)) {
            throw new IllegalArgumentException(
                    "Current password does not match. Request a password reset email if you cannot sign in."
            );
        }
        employee.setPassword(passwordEncoder.encode(newPassword));
        employee.setPasswordChangeRequired(false);
        employeeRepository.save(employee);
    }

    public Employee findAccountForPasswordHelp(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Enter the cyond email or the Gorle employee code");
        }
        String typed = email.trim();
        List<Employee> matches = employeeRepository.findAllByEmailIgnoreCase(typed);
        if (matches == null || matches.isEmpty()) {
            matches = employeeRepository.findAllByEmployeeCodeIgnoreCase(typed);
        }
        Employee employee = com.zidio.nexushr.security.EmployeeAccountChooser.choose(matches, null);
        if (employee == null) {
            throw new IllegalArgumentException("No account uses that email or employee code");
        }
        if (!employee.isActive()
                || employee.getLifecycleStatus() == EmployeeLifecycleStatus.OFFBOARDED
                || employee.getLifecycleStatus() == EmployeeLifecycleStatus.OFFBOARDING) {
            throw new IllegalArgumentException("This account is not active");
        }
        return employee;
    }

    public String newSignInPassword() {
        SecureRandom random = new SecureRandom();
        char[] alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();
        char[] value = new char[10];
        for (int index = 0; index < value.length; index++) {
            value[index] = alphabet[random.nextInt(alphabet.length)];
        }
        return new String(value);
    }

    public void storeEmailedPassword(Long employeeId, String temporary) {
        if (employeeId == null || temporary == null || temporary.length() < 8) {
            throw new IllegalArgumentException("Password must contain at least 8 characters");
        }
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new IllegalArgumentException("No account uses this email"));
        requirePasswordMayChange(employee);
        employee.setPassword(passwordEncoder.encode(temporary));
        employee.setPasswordChangeRequired(true);
        employeeRepository.save(employee);
    }

    public void requirePasswordMayChange(Employee employee) {
        if (isFixedManagementAccount(employee)) {
            throw new IllegalArgumentException("This management login uses a fixed password. Contact the system owner.");
        }
    }

    private static boolean isFixedManagementAccount(Employee employee) {
        RoleType role = employee == null ? null : employee.getRoleType();
        return role == RoleType.HR || role == RoleType.SUPER_ADMIN;
    }

    private Employee requireStaffAccount(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Enter your email");
        }
        Employee employee = employeeRepository.findByEmailIgnoreCase(email.trim())
                .orElseThrow(() -> new IllegalArgumentException("No employee account uses this email"));
        RoleType role = employee.getRoleType();
        if (role == RoleType.ADMIN || role == RoleType.HR || role == RoleType.SUPER_ADMIN) {
            throw new IllegalArgumentException("HR and admin passwords stay on the HR login.");
        }
        if (!employee.isActive()) {
            throw new IllegalArgumentException("This account is not active");
        }
        return employee;
    }

    private boolean currentPasswordMatches(Employee employee, String rawPassword) {
        String stored = employee.getPassword();

        if (rawPassword == null
                || stored == null
                || stored.isBlank()
                || ExcelPayrollService.UNSET_PASSWORD_HASH.equals(stored)) {
            return false;
        }

        try {
            return passwordEncoder.matches(rawPassword, stored);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static String companyCode(Employee employee) {
        return employee.getCompany() == null ? "CYOND" : employee.getCompany().getCode();
    }

    public void delete(Long id) {
        Employee employee = findById(id);
        RoleType role = employee.getRoleType();
        if (role == RoleType.HR || role == RoleType.ADMIN || role == RoleType.SUPER_ADMIN) {
            throw new IllegalArgumentException("HR and admin accounts stay. Delete an employee or a manager.");
        }
        entityManager.createNativeQuery(
                "UPDATE employees SET reporting_manager_id = NULL WHERE reporting_manager_id = :id")
                .setParameter("id", id)
                .executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE attendance_audit_logs SET actor_employee_id = NULL WHERE actor_employee_id = :id")
                .setParameter("id", id)
                .executeUpdate();
        for (String table : List.of(
                "attendance_selfies",
                "attendance_audit_logs",
                "attendance_records",
                "leave_requests",
                "payroll_records",
                "performance_goals",
                "performance_reviews",
                "employee_documents",
                "employee_lifecycle_history",
                "notifications")) {
            entityManager.createNativeQuery("DELETE FROM " + table + " WHERE employee_id = :id")
                    .setParameter("id", id)
                    .executeUpdate();
        }
        entityManager.createNativeQuery(
                "DELETE FROM performance_feedback WHERE employee_id = :id OR reviewer_id = :id")
                .setParameter("id", id)
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();
        employeeRepository.deleteById(id);
    }
}
