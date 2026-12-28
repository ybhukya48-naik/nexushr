package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Company;
import com.zidio.nexushr.domain.CompanyWorkingHoursSettings;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeWorkingHoursSettings;
import com.zidio.nexushr.repository.CompanyRepository;
import com.zidio.nexushr.repository.CompanyWorkingHoursSettingsRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.repository.EmployeeWorkingHoursSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.Locale;

@Service
public class CompanyWorkingHoursSettingsService {

    private final CompanyWorkingHoursSettingsRepository settingsRepository;
    private final CompanyRepository companyRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeWorkingHoursSettingsRepository employeeSettingsRepository;

    public CompanyWorkingHoursSettingsService(
            CompanyWorkingHoursSettingsRepository settingsRepository,
            CompanyRepository companyRepository,
            EmployeeRepository employeeRepository,
            EmployeeWorkingHoursSettingsRepository employeeSettingsRepository) {
        this.settingsRepository = settingsRepository;
        this.companyRepository = companyRepository;
        this.employeeRepository = employeeRepository;
        this.employeeSettingsRepository = employeeSettingsRepository;
    }

    @Transactional(readOnly = true)
    public CompanyWorkingHoursSettings getSettings(String companyCode) {
        String code = normalizeCompanyCode(companyCode);
        validateCompany(code);

        return settingsRepository.findById(code)
                .orElseThrow(() -> new IllegalStateException(
                        "Working hours settings not configured for: " + code));
    }

    @Transactional
    public CompanyWorkingHoursSettings updateSettings(
            String companyCode,
            LocalTime shiftStart,
            LocalTime arrivalBufferEnd,
            int dailyRequiredMinutes,
            boolean flexibleLunch) {

        String code = normalizeCompanyCode(companyCode);
        validateCompany(code);
        validateSettings(shiftStart, arrivalBufferEnd, dailyRequiredMinutes);

        CompanyWorkingHoursSettings settings = settingsRepository.findById(code)
                .orElseThrow(() -> new IllegalStateException(
                        "Working hours settings not configured for: " + code));

        settings.setShiftStart(shiftStart);
        settings.setArrivalBufferEnd(arrivalBufferEnd);
        settings.setDailyRequiredMinutes(dailyRequiredMinutes);
        settings.setFlexibleLunch(flexibleLunch);

        return settingsRepository.save(settings);
    }

    @Transactional(readOnly = true)
    public EffectiveWorkingHoursSettings getEmployeeSettings(Long employeeId) {
        Employee employee = findEmployee(employeeId);
        String companyCode = employee.getCompany().getCode();
        CompanyWorkingHoursSettings companySettings = getSettings(companyCode);

        return employeeSettingsRepository.findByEmployee_Id(employeeId)
                .map(override -> toEffective(employee, override, true))
                .orElseGet(() -> toEffective(employee, companySettings, false));
    }

    @Transactional
    public EffectiveWorkingHoursSettings updateEmployeeSettings(
            Long employeeId,
            LocalTime shiftStart,
            LocalTime arrivalBufferEnd,
            int dailyRequiredMinutes,
            boolean flexibleLunch) {

        validateSettings(shiftStart, arrivalBufferEnd, dailyRequiredMinutes);

        Employee employee = findEmployee(employeeId);

        EmployeeWorkingHoursSettings settings =
                employeeSettingsRepository.findByEmployee_Id(employeeId)
                        .orElseGet(EmployeeWorkingHoursSettings::new);

        settings.setEmployee(employee);
        settings.setShiftStart(shiftStart);
        settings.setArrivalBufferEnd(arrivalBufferEnd);
        settings.setDailyRequiredMinutes(dailyRequiredMinutes);
        settings.setFlexibleLunch(flexibleLunch);

        EmployeeWorkingHoursSettings saved =
                employeeSettingsRepository.save(settings);

        return toEffective(employee, saved, true);
    }

    @Transactional
    public void deleteEmployeeSettings(Long employeeId) {
        findEmployee(employeeId);
        employeeSettingsRepository.findByEmployee_Id(employeeId)
                .ifPresent(employeeSettingsRepository::delete);
    }

    @Transactional(readOnly = true)
    public int effectiveDailyRequiredMinutes(Employee employee) {
        if (employee == null || employee.getId() == null) {
            return 540;
        }

        try {
            return getEmployeeSettings(employee.getId()).dailyRequiredMinutes();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return 540;
        }
    }

    private Employee findEmployee(Long employeeId) {
        if (employeeId == null) {
            throw new IllegalArgumentException("Employee ID is required.");
        }

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Employee not found: " + employeeId));

        if (employee.getCompany() == null) {
            throw new IllegalStateException(
                    "Employee is not assigned to a company.");
        }

        validateCompany(employee.getCompany().getCode());
        return employee;
    }

    private EffectiveWorkingHoursSettings toEffective(
            Employee employee,
            EmployeeWorkingHoursSettings settings,
            boolean employeeOverride) {
        return new EffectiveWorkingHoursSettings(
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getFullName(),
                employee.getCompany().getCode(),
                settings.getShiftStart(),
                settings.getArrivalBufferEnd(),
                settings.getDailyRequiredMinutes(),
                settings.isFlexibleLunch(),
                employeeOverride);
    }

    private EffectiveWorkingHoursSettings toEffective(
            Employee employee,
            CompanyWorkingHoursSettings settings,
            boolean employeeOverride) {
        return new EffectiveWorkingHoursSettings(
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getFullName(),
                employee.getCompany().getCode(),
                settings.getShiftStart(),
                settings.getArrivalBufferEnd(),
                settings.getDailyRequiredMinutes(),
                settings.isFlexibleLunch(),
                employeeOverride);
    }

    private String normalizeCompanyCode(String companyCode) {
        if (companyCode == null || companyCode.isBlank()) {
            throw new IllegalArgumentException("Company code is required.");
        }
        return companyCode.trim().toUpperCase(Locale.ROOT);
    }

    private void validateCompany(String code) {
        Company company = companyRepository.findByCodeIgnoreCase(code)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown company: " + code));

        if (!company.isActive()) {
            throw new IllegalArgumentException("Company is inactive: " + code);
        }
    }

    private void validateSettings(
            LocalTime shiftStart,
            LocalTime arrivalBufferEnd,
            int dailyRequiredMinutes) {

        if (shiftStart == null || arrivalBufferEnd == null) {
            throw new IllegalArgumentException("Both shift times are required.");
        }

        if (!arrivalBufferEnd.isAfter(shiftStart)) {
            throw new IllegalArgumentException(
                    "Arrival buffer end must be later than shift start.");
        }

        if (dailyRequiredMinutes < 1 || dailyRequiredMinutes > 1440) {
            throw new IllegalArgumentException(
                    "Daily duration must be between 1 and 1440 minutes.");
        }
    }

    public record EffectiveWorkingHoursSettings(
            Long employeeId,
            String employeeCode,
            String employeeName,
            String companyCode,
            LocalTime shiftStart,
            LocalTime arrivalBufferEnd,
            int dailyRequiredMinutes,
            boolean flexibleLunch,
            boolean employeeOverride) {
    }
}