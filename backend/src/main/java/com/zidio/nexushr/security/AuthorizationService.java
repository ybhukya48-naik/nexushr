package com.zidio.nexushr.security;

import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.LeaveRequest;
import com.zidio.nexushr.domain.Notification;
import com.zidio.nexushr.domain.PayrollRecord;
import com.zidio.nexushr.domain.PerformanceFeedback;
import com.zidio.nexushr.domain.PerformanceGoal;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.LeaveRequestRepository;
import com.zidio.nexushr.repository.NotificationRepository;
import com.zidio.nexushr.repository.PayrollRepository;
import com.zidio.nexushr.repository.PerformanceFeedbackRepository;
import com.zidio.nexushr.repository.PerformanceGoalRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.List;

@Service("authorizationService")
public class AuthorizationService {

    private final EmployeeRepository employeeRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final PayrollRepository payrollRepository;
    private final NotificationRepository notificationRepository;
    private final PerformanceGoalRepository performanceGoalRepository;
    private final PerformanceFeedbackRepository performanceFeedbackRepository;

    public AuthorizationService(
            EmployeeRepository employeeRepository,
            LeaveRequestRepository leaveRequestRepository,
            PayrollRepository payrollRepository,
            NotificationRepository notificationRepository,
            PerformanceGoalRepository performanceGoalRepository,
            PerformanceFeedbackRepository performanceFeedbackRepository) {

        this.employeeRepository = employeeRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.payrollRepository = payrollRepository;
        this.notificationRepository = notificationRepository;
        this.performanceGoalRepository = performanceGoalRepository;
        this.performanceFeedbackRepository = performanceFeedbackRepository;
    }

    public boolean isSelf(
            Long employeeId,
            Authentication authentication) {

        if (employeeId == null || authentication == null) {
            return false;
        }

        if (hasManagementRole(authentication)) {
            Employee target = employeeRepository.findById(employeeId).orElse(null);
            return canSeeEmployee(target, authentication);
        }

        Employee employee = findAuthenticatedEmployee(authentication);

        return employee != null
                && employee.getId().equals(employeeId);
    }

    public boolean isEmployeeSelfOrManagement(
            Long employeeId,
            Authentication authentication) {

        return isSelf(employeeId, authentication);
    }

    public boolean seesAllCompanies(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_SUPER_ADMIN".equals(authority.getAuthority()));
    }

    public boolean canSeeEmployee(Employee employee, Authentication authentication) {
        // Shared HR/Admin mailboxes use Entity to switch companies in the UI,
        // so they can read both Cyond and Gorle staff. Super admin can too.
        if (seesAllCompanies(authentication)
                || hasAuthority(authentication, "ROLE_HR")
                || hasAuthority(authentication, "ROLE_ADMIN")) {
            return true;
        }
        if (employee == null || employee.getCompany() == null || employee.getCompany().getCode() == null) {
            return false;
        }
        Employee self = findAuthenticatedEmployee(authentication);
        if (self == null || self.getCompany() == null || self.getCompany().getCode() == null) {
            return false;
        }
// Managers can see themselves and direct reports in their own company.
        if (hasAuthority(authentication, "ROLE_MANAGER")) {
            return self.getCompany().getCode().equalsIgnoreCase(employee.getCompany().getCode())
                    && (self.getId().equals(employee.getId())
                        || self.getId().equals(employee.getReportingManagerId()));
        }
        // Employees stay inside their own company only.
        return self.getCompany().getCode().equalsIgnoreCase(employee.getCompany().getCode());
    }

    public boolean canViewPayrollEmployee(Long employeeId, Authentication authentication) {
        if (employeeId == null || authentication == null) {
            return false;
        }
        if (seesAllCompanies(authentication) || hasAuthority(authentication, "ROLE_HR")
                || hasAuthority(authentication, "ROLE_ADMIN")) {
            return canSeeEmployeeId(employeeId, authentication);
        }
        Employee self = findAuthenticatedEmployee(authentication);
        return self != null && employeeId.equals(self.getId());
    }

    public String ownCompanyCode(Authentication authentication) {
        Employee self = findAuthenticatedEmployee(authentication);
        if (self == null || self.getCompany() == null) {
            return null;
        }
        return self.getCompany().getCode();
    }

    public boolean canSeeEmployeeId(Long employeeId, Authentication authentication) {
        if (seesAllCompanies(authentication)) {
            return true;
        }
        if (employeeId == null) {
            return false;
        }
        return canSeeEmployee(employeeRepository.findById(employeeId).orElse(null), authentication);
    }

    private boolean hasAuthority(Authentication authentication, String authority) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(item -> authority.equals(item.getAuthority()));
    }

    public boolean hasManagementRole(
            Authentication authentication) {

        if (authentication == null
                || authentication.getAuthorities() == null) {
            return false;
        }

        return authentication.getAuthorities()
                .stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_ADMIN")
                        || authority.getAuthority().equals("ROLE_SUPER_ADMIN")
                        || authority.getAuthority().equals("ROLE_HR")
                        || authority.getAuthority().equals("ROLE_MANAGER"));
    }

    public Long authenticatedEmployeeId(
            Authentication authentication) {

        Employee employee =
                findAuthenticatedEmployee(authentication);

        return employee == null
                ? null
                : employee.getId();
    }

    public boolean canAccessLeave(
            Long leaveId,
            Authentication authentication) {

        if (leaveId == null) {
            return false;
        }

        return leaveRequestRepository.findById(leaveId)
                .map(leave ->
                        isSelf(
                                leave.getEmployee().getId(),
                                authentication))
                .orElse(false);
    }

    public boolean canAccessPayroll(
            Long payrollId,
            Authentication authentication) {

        if (payrollId == null) {
            return false;
        }

        return payrollRepository.findById(payrollId)
                .map(payroll ->
                        canViewPayrollEmployee(
                                payroll.getEmployee().getId(),
                                authentication))
                .orElse(false);
    }

    public boolean canAccessNotification(
            Long notificationId,
            Authentication authentication) {

        if (notificationId == null) {
            return false;
        }

        return notificationRepository.findById(notificationId)
                .map(notification ->
                        isSelf(
                                notification.getEmployeeId(),
                                authentication))
                .orElse(false);
    }

    public boolean canAccessGoal(
            Long goalId,
            Authentication authentication) {

        if (goalId == null) {
            return false;
        }

        return performanceGoalRepository.findById(goalId)
                .map(goal -> goal.getEmployee() != null
                        && isSelf(goal.getEmployee().getId(), authentication))
                .orElse(false);
    }

    public boolean canAccessFeedback(
            Long feedbackId,
            Authentication authentication) {

        if (feedbackId == null) {
            return false;
        }

        return performanceFeedbackRepository.findById(feedbackId)
                .map(feedback ->
                        (feedback.getEmployee() != null
                                && isSelf(feedback.getEmployee().getId(), authentication))
                        || (feedback.getReviewer() != null
                                && isSelf(feedback.getReviewer().getId(), authentication)))
                .orElse(false);
    }

    public boolean canAccessReviewer(
            Long reviewerId,
            Authentication authentication) {

        return isSelf(reviewerId, authentication);
    }

    private Employee findAuthenticatedEmployee(
            Authentication authentication) {

        if (authentication == null
                || authentication.getName() == null
                || authentication.getName().isBlank()) {
            return null;
        }

        Object details = authentication.getDetails();
        if (details instanceof Number employeeId) {
            return employeeRepository.findById(employeeId.longValue()).orElse(null);
        }

        String login = authentication.getName().trim();
        String preferredRole = preferredRole(authentication);
        List<Employee> matches = employeeRepository.findAllByEmailIgnoreCase(login);
        if (matches == null || matches.isEmpty()) {
            matches = employeeRepository.findAllByEmployeeCodeIgnoreCase(login);
        }
        return EmployeeAccountChooser.choose(matches, preferredRole);
    }

    private static String preferredRole(Authentication authentication) {
        if (authentication.getAuthorities() == null) {
            return null;
        }
        return authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority != null && authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .filter(role -> !role.isBlank())
                .findFirst()
                .orElse(null);
    }
}
