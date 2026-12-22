package com.zidio.nexushr.web;

import com.zidio.nexushr.domain.CompanyWorkingHoursSettings;
import com.zidio.nexushr.service.CompanyWorkingHoursSettingsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
    @PreAuthorize("hasAnyRole('HR', 'SUPER_ADMIN')")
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

    public record UpdateWorkingHoursRequest(
            LocalTime shiftStart,
            LocalTime arrivalBufferEnd,
            int dailyRequiredMinutes,
            boolean flexibleLunch) {
    }
}
