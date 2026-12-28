package com.zidio.nexushr.repository;

import com.zidio.nexushr.domain.EmployeeWorkingHoursSettings;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EmployeeWorkingHoursSettingsRepository
        extends JpaRepository<EmployeeWorkingHoursSettings, Long> {

    Optional<EmployeeWorkingHoursSettings> findByEmployee_Id(Long employeeId);
}