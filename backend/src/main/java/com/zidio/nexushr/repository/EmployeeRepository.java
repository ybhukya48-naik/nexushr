package com.zidio.nexushr.repository;

import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.RoleType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    @Override
    @EntityGraph(attributePaths = "company")
    List<Employee> findAll();

    Optional<Employee> findByEmail(String email);

    Optional<Employee> findByEmailIgnoreCase(String email);

    List<Employee> findAllByEmailIgnoreCase(String email);

    @Query(value = """
            SELECT e.email, e.password, e.employee_code, e.role_type, e.active, e.lifecycle_status,
                   e.full_name, c.code, e.password_change_required, e.profile_completed, e.id
            FROM employees e
            LEFT JOIN companies c ON c.id = e.company_id
            WHERE lower(trim(e.employee_code)) = lower(trim(:login))
               OR lower(trim(e.email)) = lower(trim(:login))
               OR (
                    length(right(regexp_replace(:login, '[^0-9]', '', 'g'), 10)) = 10
                    AND right(regexp_replace(coalesce(e.phone, ''), '[^0-9]', '', 'g'), 10)
                        = right(regexp_replace(:login, '[^0-9]', '', 'g'), 10)
                  )
            ORDER BY e.id DESC
            """, nativeQuery = true)
    List<Object[]> findLoginMatches(@Param("login") String login);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query(value = """
            UPDATE employees
            SET password = :password
            WHERE lower(trim(email)) = lower(trim(:email))
              AND COALESCE(active, true) = true
              AND (role_type IS NULL OR role_type NOT IN ('ADMIN', 'HR', 'SUPER_ADMIN'))
            """, nativeQuery = true)
    int updateEmployeePassword(@Param("email") String email, @Param("password") String password);

    @Query(value = """
            SELECT role_type
            FROM employees
            WHERE lower(trim(email)) = lower(trim(:email))
            """, nativeQuery = true)
    List<String> findRoleTypesByEmail(@Param("email") String email);

    Optional<Employee> findByEmployeeCode(String employeeCode);

    Optional<Employee> findByEmployeeCodeIgnoreCase(String employeeCode);

    List<Employee> findAllByEmployeeCodeIgnoreCase(String employeeCode);

    boolean existsByEmail(String email);

    boolean existsByEmployeeCode(String employeeCode);

    @Query(value = """
            SELECT COUNT(*) > 0
            FROM employees
            WHERE length(:digits) = 10
              AND right(regexp_replace(coalesce(phone, ''), '[^0-9]', '', 'g'), 10) = :digits
            """, nativeQuery = true)
    boolean existsByPhoneDigits(@Param("digits") String digits);

    @Query(value = """
            SELECT *
            FROM employees
            WHERE length(:digits) = 10
              AND right(regexp_replace(coalesce(phone, ''), '[^0-9]', '', 'g'), 10) = :digits
            ORDER BY id
            LIMIT 1
            """, nativeQuery = true)
    Optional<Employee> findFirstByPhoneDigits(@Param("digits") String digits);

    long countByLifecycleStatus(EmployeeLifecycleStatus lifecycleStatus);

    long countByRoleType(RoleType roleType);

    List<Employee> findByActiveTrueAndLifecycleStatus(EmployeeLifecycleStatus lifecycleStatus);

    List<Employee> findByRoleTypeAndActiveTrue(RoleType roleType);

    List<Employee> findByReportingManagerIdAndActiveTrue(Long reportingManagerId);

    @Query("""
        SELECT e.department, COUNT(e)
        FROM Employee e
        GROUP BY e.department
        ORDER BY e.department
    """)
    List<Object[]> countEmployeesByDepartment();

    @Query("""
        SELECT e.roleType, COUNT(e)
        FROM Employee e
        GROUP BY e.roleType
        ORDER BY e.roleType
    """)
    List<Object[]> countEmployeesByRole();
    Optional<Employee> findByFullNameIgnoreCase(String fullName);
}
