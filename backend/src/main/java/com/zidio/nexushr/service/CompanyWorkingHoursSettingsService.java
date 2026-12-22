package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Company;
import com.zidio.nexushr.domain.CompanyWorkingHoursSettings;
import com.zidio.nexushr.repository.CompanyRepository;
import com.zidio.nexushr.repository.CompanyWorkingHoursSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.Locale;

@Service
public class CompanyWorkingHoursSettingsService {

    private final CompanyWorkingHoursSettingsRepository settingsRepository;
    private final CompanyRepository companyRepository;

    public CompanyWorkingHoursSettingsService(
            CompanyWorkingHoursSettingsRepository settingsRepository,
            CompanyRepository companyRepository) {
        this.settingsRepository = settingsRepository;
        this.companyRepository = companyRepository;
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
}
