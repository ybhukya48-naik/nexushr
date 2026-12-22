package com.zidio.nexushr.repository;

import com.zidio.nexushr.domain.CompanyWorkingHoursSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyWorkingHoursSettingsRepository
        extends JpaRepository<CompanyWorkingHoursSettings, String> {
}
