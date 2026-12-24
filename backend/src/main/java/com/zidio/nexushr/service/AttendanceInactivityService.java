package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.NotificationChannel;
import com.zidio.nexushr.domain.NotificationType;
import com.zidio.nexushr.domain.RoleType;
import com.zidio.nexushr.repository.AttendanceRepository;
import com.zidio.nexushr.repository.CompanyHolidayRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Lazy(false)
public class AttendanceInactivityService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceInactivityService.class);

    private final EmployeeRepository employeeRepository;
    private final AttendanceRepository attendanceRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final AttendancePolicyService attendancePolicyService;

    @Autowired(required = false)
    private CompanyHolidayRepository companyHolidayRepository;

    public AttendanceInactivityService(
            EmployeeRepository employeeRepository,
            AttendanceRepository attendanceRepository,
            NotificationRepository notificationRepository,
            NotificationService notificationService,
            AttendancePolicyService attendancePolicyService) {
        this.employeeRepository = employeeRepository;
        this.attendanceRepository = attendanceRepository;
        this.notificationRepository = notificationRepository;
        this.notificationService = notificationService;
        this.attendancePolicyService = attendancePolicyService;
    }

    @Scheduled(cron = "0 0 11 * * MON-SAT", zone = "Asia/Kolkata")
    @Transactional
    public void alertMissingCheckIn() {
        scan(true);
    }

    @Scheduled(cron = "0 0 23 * * MON-SAT", zone = "Asia/Kolkata")
    @Transactional
    public void alertMissingCheckOut() {
        scan(false);
    }

    @Scheduled(cron = "0 5 14 * * MON-SAT", zone = "Asia/Kolkata")
    @Transactional
    public void alertMissedLunchReturn() {
        // Lunch is a flexible hour chosen by the employee, not a 1:00-2:00 deadline.
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    @Transactional
    public void closeExpiredOpenSessions() {
        closeExpiredOpenSessions(LocalDateTime.now(AttendanceService.COMPANY_ZONE));
    }

    @Transactional
    void closeExpiredOpenSessions(LocalDateTime now) {
        for (Long recordId : attendanceRepository.findOpenRecordIds()) {
            try {
                AttendanceRecord record = attendanceRepository.lockById(recordId).orElse(null);
                if (record == null || record.getCheckInTime() == null || record.getCheckOutTime() != null) {
                    continue;
                }

                Employee employee = record.getEmployee();
                if (employee == null || employee.isSiteVisitor()) {
                    continue;
                }

                LocalDate recordDate = record.getAttendanceDate() != null
                        ? record.getAttendanceDate()
                        : record.getCheckInTime().toLocalDate();

                boolean today = recordDate.equals(now.toLocalDate());

                if (today && record.getLunchStartedAt() != null) {
                    continue;
                }

                LocalDateTime sessionStart = record.getSessionStartedAt();

                if (today) {
                    if (sessionStart == null) {
                        continue;
                    }

                    LocalDateTime lastConfirmed = AttendanceRules.inactivityMeasuredFrom(
                            record.getLastActivityAt(), sessionStart);

                    int inactiveMinutes = AttendanceRules.countableInactiveMinutes(
                            lastConfirmed, now);

                    if (inactiveMinutes > AttendanceRules.INACTIVE_LIMIT_MINUTES
                            && !AttendanceRules.duringInactivityGrace(now.toLocalTime())) {
                        attendancePolicyService.checkoutBecauseDesktopIdle(record);
                        attendanceRepository.save(record);

                        if (employee.getId() != null) {
                            String marker = recordDate + " idle checkout";
                            notify(employee, "Checked out",
                                    marker + ". The desktop was idle for more than 30 minutes, so you were checked out. Check in again to continue.",
                                    false);
                            notifyReportingManager(employee, marker,
                                    "was checked out because the desktop was idle for more than 30 minutes",
                                    false);
                        }
                        continue;
                    }

                    continue;
                }

                // Previous-day forgotten check-in cleanup remains unchanged.
                LocalDateTime deadline = AttendanceRules.automaticLogoutAt(record.getCheckInTime());

                boolean heartbeatExpired =
                        attendancePolicyService.closeIfHeartbeatExpired(record, now);

                if (!heartbeatExpired) {
                    if (deadline == null || now.isBefore(deadline)) {
                        continue;
                    }
                    attendancePolicyService.automaticLogout(record);
                }

                attendanceRepository.save(record);

                if (employee.getId() == null) {
                    continue;
                }

                String marker = recordDate + " automatic logout";

                if (heartbeatExpired) {
                    notify(employee, "Automatic logout",
                            marker + ". Check-out was saved at the last heartbeat after 30 minutes without a heartbeat.",
                            false);
                    notifyReportingManager(employee, marker,
                            "was checked out after 30 minutes without a heartbeat",
                            false);
                } else {
                    notify(employee, "Automatic logout",
                            marker + ". Check-out was saved at the scheduled automatic logout deadline.",
                            false);
                    notifyReportingManager(employee, marker,
                            "was checked out at the scheduled automatic logout deadline",
                            false);
                }

            } catch (RuntimeException ex) {
                log.warn("Could not close a forgotten check-in for record {}", recordId, ex);
            }
        }
    }
    @Scheduled(cron = "0 */5 9-22 * * MON-SAT", zone = "Asia/Kolkata")
    @Transactional
    public void alertChromeInactive() {
        LocalDateTime now = LocalDateTime.now(AttendanceService.COMPANY_ZONE);
        if (AttendanceRules.duringInactivityGrace(now.toLocalTime())) {
            return;
        }
        LocalDate today = now.toLocalDate();
        for (AttendanceRecord record : attendanceRepository.findByAttendanceDate(today)) {
            if (record.getCheckInTime() == null || record.getCheckOutTime() != null) {
                continue;
            }
            if (record.getEmployee() != null && record.getEmployee().isSiteVisitor()) {
                continue;
            }
            LocalDateTime sessionStart = record.getSessionStartedAt() != null
                    ? record.getSessionStartedAt()
                    : record.getCheckInTime();
            int gap = AttendanceRules.countableInactiveMinutes(
                    AttendanceRules.inactivityMeasuredFrom(record.getLastActivityAt(), sessionStart),
                    now);
            if (gap > AttendanceRules.INACTIVE_LIMIT_MINUTES) {
                attendancePolicyService.checkoutBecauseDesktopIdle(record);
                attendanceRepository.save(record);
                Employee employee = record.getEmployee();
                if (employee == null || employee.getId() == null) {
                    continue;
                }
                String marker = today + " idle checkout";
                notify(
                        employee,
                        "Checked out",
                        marker + ". The desktop was idle for more than 30 minutes, so you were checked out. Check in again to continue.",
                        false);
                notifyReportingManager(
                        employee,
                        marker,
                        "was checked out because the desktop was idle for more than 30 minutes",
                        false);
            }
        }
    }

    void scan(boolean missingCheckIn) {
        LocalDate today = LocalDate.now(AttendanceService.COMPANY_ZONE);
        List<Employee> people = employeeRepository.findAll();
        for (Employee employee : people) {
            if (employee.getId() == null || !employee.isActive()) {
                continue;
            }
            String companyCode = employee.getCompany() == null
                    ? null
                    : employee.getCompany().getCode();
            if (HoursPayPolicy.expectedMinutes(today, today, HoursPayPolicy.gorle(companyCode)) == 0
                    || isCompanyHoliday(today, companyCode)) {
                continue;
            }
            try {
                if (missingCheckIn) {
                    markMissingCheckIn(employee, today);
                } else {
                    markMissingCheckOut(employee, today);
                }
            } catch (RuntimeException ex) {
                log.warn("Attendance inactive alert failed for employee {}", employee.getId(), ex);
            }
        }
    }

    private boolean isCompanyHoliday(LocalDate today, String companyCode) {
        if (companyHolidayRepository == null) {
            return false;
        }
        return companyHolidayRepository.findByHolidayDateBetween(today, today).stream()
                .anyMatch(holiday -> {
                    String code = holiday.getCompanyCode();
                    if (code == null || code.isBlank() || code.equalsIgnoreCase(companyCode)) {
                        return true;
                    }

                    return "CYOND".equalsIgnoreCase(code)
                            && HoursPayPolicy.gorle(companyCode)
                            && holiday.getHolidayDate() != null
                            && holiday.getHolidayDate().getYear() == 2027;
                });
    }

    private void markMissingCheckIn(Employee employee, LocalDate today) {
        AttendanceRecord record = attendanceRepository
                .findByEmployee_IdAndAttendanceDate(employee.getId(), today)
                .orElse(null);
        if (record != null && record.getCheckInTime() != null) {
            return;
        }
        if (record == null) {
            record = new AttendanceRecord();
            record.setEmployee(employee);
            record.setAttendanceDate(today);
            record.setWorkMinutes(0);
            record.setLateArrivalMinutes(0);
            record.setOvertimeMinutes(0);
            record.setClosedWorkMinutes(0);
            record.setBreakMinutes(0);
        }
        record.setAttendanceStatus("LEAVE");
        attendanceRepository.save(record);
        String marker = today + " missing check-in";
        notify(
                employee,
                "Check-in missing",
                marker + ". You did not check in, so this day is marked as leave for attendance reporting.");
        notifyReportingManager(employee, marker, "did not check in");
    }

    private void markMissingCheckOut(Employee employee, LocalDate today) {
        AttendanceRecord record = attendanceRepository
                .findByEmployee_IdAndAttendanceDate(employee.getId(), today)
                .orElse(null);
        if (record == null || record.getCheckInTime() == null || record.getCheckOutTime() != null) {
            return;
        }
        if (!employee.isSiteVisitor()) {
            return;
        }
        attendancePolicyService.automaticLogout(record);
        attendanceRepository.save(record);
        String marker = today + " automatic logout";
        notify(
                employee,
                "Automatic logout",
                marker + ". Check-out was saved at the earlier of 9 hours after check-in or 19:30. The attendance record is kept.");
        notifyReportingManager(employee, marker, "was checked out automatically at the earlier of 9 hours after check-in or 19:30", true);
    }

    private void notifyReportingManager(Employee employee, String marker, String reason) {
        notifyReportingManager(employee, marker, reason, true);
    }

    private void notifyReportingManager(Employee employee, String marker, String reason, boolean email) {
        Long managerId = employee.getReportingManagerId();
        if (managerId == null || managerId.equals(employee.getId())) {
            return;
        }
        employeeRepository.findById(managerId).ifPresent(manager -> {
            if (manager.getId() == null || !manager.isActive()) {
                return;
            }
            if (manager.getRoleType() == RoleType.HR
                    || manager.getRoleType() == RoleType.ADMIN
                    || manager.getRoleType() == RoleType.SUPER_ADMIN) {
                return;
            }
            notify(
                    manager,
                    "Attendance inactive",
                    employee.getFullName()
                            + " ("
                            + employee.getEmployeeCode()
                            + ") "
                            + reason
                            + ". "
                            + marker
                            + ".",
                    email);
        });
    }

    private void notify(Employee employee, String title, String message) {
        notify(employee, title, message, true);
    }

    private void notify(Employee employee, String title, String message, boolean email) {
        boolean alreadySent = notificationRepository
                .existsByEmployeeIdAndNotificationTypeAndMessageContaining(
                        employee.getId(),
                        NotificationType.REMINDER,
                        message);
        if (alreadySent) {
            return;
        }
        boolean hasEmail = employee.getEmail() != null && !employee.getEmail().isBlank();
        notificationService.sendNotification(
                employee.getId(),
                title,
                message,
                NotificationType.REMINDER,
                email && hasEmail ? NotificationChannel.EMAIL : NotificationChannel.IN_APP,
                employee.getEmail(),
                null);
    }
}

@Component
class CloseExpiredAttendanceOnStartup implements ApplicationRunner {

    private final AttendanceInactivityService attendanceInactivityService;

    CloseExpiredAttendanceOnStartup(AttendanceInactivityService attendanceInactivityService) {
        this.attendanceInactivityService = attendanceInactivityService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            attendanceInactivityService.closeExpiredOpenSessions();
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(CloseExpiredAttendanceOnStartup.class)
                    .warn("Could not close a forgotten check-in", ex);
        }
    }
}
