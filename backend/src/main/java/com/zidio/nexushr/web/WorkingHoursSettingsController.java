package com.zidio.nexushr.web;

import com.zidio.nexushr.domain.CompanyWorkingHoursSettings;
import com.zidio.nexushr.service.CompanyWorkingHoursSettingsService;
import com.zidio.nexushr.service.CompanyWorkingHoursSettingsService.EffectiveWorkingHoursSettings;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalTime;

@RestController
@RequestMapping("/api/v1/working-hours-settings")
public class WorkingHoursSettingsController {

    private final CompanyWorkingHoursSettingsService settingsService;

    public WorkingHoursSettingsController(
            CompanyWorkingHoursSettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping("/{companyCode}")
    @PreAuthorize("hasAnyRole('HR', 'ADMIN', 'SUPER_ADMIN')")
    public CompanyWorkingHoursSettings getSettings(
            @PathVariable String companyCode) {
        return settingsService.getSettings(companyCode);
    }

    @PutMapping("/{companyCode}")
    @PreAuthorize("hasRole('HR')")
    public CompanyWorkingHoursSettings updateSettings(
            @PathVariable String companyCode,
            @RequestBody UpdateWorkingHoursRequest request) {
        return settingsService.updateSettings(
                companyCode,
                request.shiftStart(),
                request.arrivalBufferEnd(),
                request.dailyRequiredMinutes(),
                request.flexibleLunch());
    }

    @GetMapping("/employee/{employeeId}")
    @PreAuthorize("hasAnyRole('HR', 'ADMIN', 'SUPER_ADMIN')")
    public EffectiveWorkingHoursSettings getEmployeeSettings(
            @PathVariable Long employeeId) {
        return settingsService.getEmployeeSettings(employeeId);
    }

    @PutMapping("/employee/{employeeId}")
    @PreAuthorize("hasRole('HR')")
    public EffectiveWorkingHoursSettings updateEmployeeSettings(
            @PathVariable Long employeeId,
            @RequestBody UpdateWorkingHoursRequest request) {
        return settingsService.updateEmployeeSettings(
                employeeId,
                request.shiftStart(),
                request.arrivalBufferEnd(),
                request.dailyRequiredMinutes(),
                request.flexibleLunch());
    }

    @DeleteMapping("/employee/{employeeId}")
    @PreAuthorize("hasRole('HR')")
    public void deleteEmployeeSettings(@PathVariable Long employeeId) {
        settingsService.deleteEmployeeSettings(employeeId);
    }

    public record UpdateWorkingHoursRequest(
            LocalTime shiftStart,
            LocalTime arrivalBufferEnd,
            int dailyRequiredMinutes,
            boolean flexibleLunch) {
    }
}