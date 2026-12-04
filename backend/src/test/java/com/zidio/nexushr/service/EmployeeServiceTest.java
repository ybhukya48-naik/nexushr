package com.zidio.nexushr.service;

import com.zidio.nexushr.domain.Company;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;
import com.zidio.nexushr.domain.RoleType;
import com.zidio.nexushr.repository.CompanyRepository;
import com.zidio.nexushr.repository.EmployeeRepository;
import com.zidio.nexushr.service.email.ResendEmailService;
import com.zidio.nexushr.web.dto.EmployeeRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmployeeServiceTest {

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private CompanyRepository companyRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private ResendEmailService resendEmailService;

    @Mock
    private EntityManager entityManager;

    @Mock
    private Query nativeQuery;

    @InjectMocks
    private EmployeeService employeeService;

    private Employee employee;
    private EmployeeRequest request;

    @BeforeEach
    void setUp() {

        employee = new Employee();
        employee.setId(1L);
        employee.setEmployeeCode("EMP001");
        employee.setFullName("Alice Smith");
        employee.setEmail("alice@example.com");
        employee.setPassword("$2a$10$encodedPassword");

        request = new EmployeeRequest();
        request.setEmployeeCode("EMP001");
        request.setFullName("Alice Smith");
        request.setEmail("alice@example.com");
        request.setPassword("Password@123");
        request.setRoleType(RoleType.EMPLOYEE);
        request.setDepartment("IT");
        request.setDesignation("Software Engineer");
        request.setJoiningDate(LocalDate.of(2026, 1, 1));
        request.setBaseSalary(new BigDecimal("50000"));
        request.setActive(true);

        Company company = new Company();
        company.setId(1L);
        company.setCode("CYOND");
        company.setName("Cyond");
        lenient().when(companyRepository.findByCodeIgnoreCase("CYOND"))
                .thenReturn(Optional.of(company));
        ReflectionTestUtils.setField(employeeService, "entityManager", entityManager);
    }

    @Test
    void create_storesAnnualCtcWithoutChangingLegacyMonthlySalary() {
        request.setAnnualCtc(new BigDecimal("1200000"));
        when(passwordEncoder.encode("Password@123")).thenReturn("encoded");
        when(employeeRepository.save(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));
        Employee saved = employeeService.create(request);
        assertThat(saved.getAnnualCtc()).isEqualByComparingTo("1200000");
        assertThat(saved.getBaseSalary()).isEqualByComparingTo("50000");
    }

    @Test
    void create_rejectsInvalidAnnualCtc() {
        request.setAnnualCtc(new BigDecimal("-1"));
        assertThatThrownBy(() -> employeeService.create(request))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("Annual CTC must be positive");
        verify(employeeRepository, never()).save(any(Employee.class));
    }

    @Test
    void findAll_returnsList() {

        when(employeeRepository.findAll())
                .thenReturn(List.of(employee));

        List<Employee> result = employeeService.findAll();

        assertThat(result)
                .hasSize(1)
                .containsExactly(employee);

        verify(employeeRepository).findAll();
    }

    @Test
    void findAll_returnsEmptyList_whenNoEmployees() {

        when(employeeRepository.findAll())
                .thenReturn(List.of());

        List<Employee> result = employeeService.findAll();

        assertThat(result).isEmpty();

        verify(employeeRepository).findAll();
    }

    @Test
    void create_savesAndReturnsEmployee() {

        when(employeeRepository.existsByEmployeeCode("EMP001"))
                .thenReturn(false);

        when(employeeRepository.existsByEmail("alice@example.com"))
                .thenReturn(false);

        when(passwordEncoder.encode("Password@123"))
                .thenReturn("$2a$10$encodedPassword");

        when(employeeRepository.save(any(Employee.class)))
                .thenReturn(employee);

        Employee result = employeeService.create(request);

        assertThat(result).isSameAs(employee);

        verify(employeeRepository)
                .existsByEmployeeCode("EMP001");

        verify(employeeRepository)
                .existsByEmail("alice@example.com");

        verify(passwordEncoder)
                .encode("Password@123");

        verify(employeeRepository)
                .save(any(Employee.class));
    }

    @Test
    void create_starterAcceptsEmployeeOwnEmail() {
        request.setStarterAccount(true);
        when(resendEmailService.sendTextEmail(anyString(), anyString(), anyString())).thenReturn("test-email-id");
        when(employeeRepository.save(any(Employee.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(employeeService.create(request).getEmail()).isEqualTo("alice@example.com");
    }

    @Test
    void create_assignsActiveManagerInSameCompany() {
        Employee manager = new Employee();
        manager.setId(5L);
        manager.setRoleType(RoleType.MANAGER);
        Company company = new Company();
        company.setCode("CYOND");
        manager.setCompany(company);
        manager.setActive(true);
        request.setReportingManagerId(5L);
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(manager));
        when(passwordEncoder.encode("Password@123")).thenReturn("hash");
        when(employeeRepository.save(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));
        assertThat(employeeService.create(request).getReportingManagerId()).isEqualTo(5L);
    }

    @Test
    void create_rejectsManagerFromAnotherCompany() {
        Employee manager = new Employee();
        manager.setId(5L);
        manager.setRoleType(RoleType.MANAGER);
        Company company = new Company();
        company.setCode("GORLE");
        manager.setCompany(company);
        manager.setActive(true);
        request.setReportingManagerId(5L);
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(manager));
        when(passwordEncoder.encode("Password@123")).thenReturn("hash");
        assertThatThrownBy(() -> employeeService.create(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("same company");
        verify(employeeRepository, never()).save(any());
    }

    @Test
    void setReportingManager_rejectsCrossCompanyAssignment() {
        Company cyond = new Company();
        cyond.setCode("CYOND");
        Company gorle = new Company();
        gorle.setCode("GORLE");
        employee.setCompany(cyond);
        Employee manager = new Employee();
        manager.setId(5L);
        manager.setActive(true);
        manager.setRoleType(RoleType.MANAGER);
        manager.setCompany(gorle);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(manager));

        assertThatThrownBy(() -> employeeService.setReportingManager(1L, 5L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same company");
        verify(employeeRepository, never()).save(any());
    }

    @Test
    void update_rejectsCompanyChangeWithOldManager() {
        Company cyond = new Company();
        cyond.setCode("CYOND");
        Company gorle = new Company();
        gorle.setCode("GORLE");
        employee.setCompany(cyond);
        employee.setReportingManagerId(5L);
        Employee manager = new Employee();
        manager.setId(5L);
        manager.setActive(true);
        manager.setRoleType(RoleType.MANAGER);
        manager.setCompany(cyond);
        EmployeeRequest update = new EmployeeRequest();
        update.setCompanyCode("GORLE");
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(manager));
        when(companyRepository.findByCodeIgnoreCase("GORLE")).thenReturn(Optional.of(gorle));

        assertThatThrownBy(() -> employeeService.update(1L, update))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("new company");
        verify(employeeRepository, never()).save(any());
    }

    @Test
    void create_withoutPassword_letsTheEmployeeChooseOneLater() {

        request.setPassword(null);

        when(employeeRepository.existsByEmployeeCode("EMP001"))
                .thenReturn(false);
        when(employeeRepository.existsByEmail("alice@example.com"))
                .thenReturn(false);
        when(employeeRepository.save(any(Employee.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Employee result = employeeService.create(request);

        assertThat(result.getPassword())
                .isEqualTo(ExcelPayrollService.UNSET_PASSWORD_HASH);
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void create_blankPassword_letsTheEmployeeChooseOneLater() {

        request.setPassword("   ");

        when(employeeRepository.existsByEmployeeCode("EMP001"))
                .thenReturn(false);
        when(employeeRepository.existsByEmail("alice@example.com"))
                .thenReturn(false);
        when(employeeRepository.save(any(Employee.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Employee result = employeeService.create(request);

        assertThat(result.getPassword())
                .isEqualTo(ExcelPayrollService.UNSET_PASSWORD_HASH);
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void create_throwsException_whenEmployeeCodeAlreadyExists() {

        when(employeeRepository.existsByEmployeeCode("EMP001"))
                .thenReturn(true);

        assertThatThrownBy(() -> employeeService.create(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Employee code already exists: EMP001");

        verify(employeeRepository)
                .existsByEmployeeCode("EMP001");

        verify(employeeRepository, never())
                .existsByEmail(anyString());

        verify(employeeRepository, never())
                .save(any(Employee.class));
    }

    @Test
    void create_throwsException_whenEmailAlreadyExists() {

        when(employeeRepository.existsByEmployeeCode("EMP001"))
                .thenReturn(false);

        when(employeeRepository.existsByEmail("alice@example.com"))
                .thenReturn(true);

        assertThatThrownBy(() -> employeeService.create(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Employee email already exists: alice@example.com");

        verify(employeeRepository)
                .existsByEmployeeCode("EMP001");

        verify(employeeRepository)
                .existsByEmail("alice@example.com");

        verify(employeeRepository, never())
                .save(any(Employee.class));
    }

    @Test
    void findById_returnsEmployee_whenFound() {

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        Employee result = employeeService.findById(1L);

        assertThat(result)
                .isSameAs(employee);

        verify(employeeRepository)
                .findById(1L);
    }

    @Test
    void findById_throwsException_whenNotFound() {

        when(employeeRepository.findById(99L))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> employeeService.findById(99L))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Employee not found with id: 99");

        verify(employeeRepository)
                .findById(99L);
    }

    @Test
    void update_assignsAndClearsValidReportingManager() {
        Company company = new Company();
        company.setCode("CYOND");
        employee.setCompany(company);
        Employee manager = new Employee();
        manager.setId(2L);
        manager.setCompany(company);
        manager.setRoleType(RoleType.MANAGER);
        manager.setActive(true);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(employeeRepository.findById(2L)).thenReturn(Optional.of(manager));
        when(employeeRepository.save(employee)).thenReturn(employee);
        EmployeeRequest update = new EmployeeRequest();
        update.setDepartment("Team B");
        update.setReportingManagerId(2L);
        employeeService.update(1L, update);
        assertThat(employee.getDepartment()).isEqualTo("Team B");
        assertThat(employee.getReportingManagerId()).isEqualTo(2L);
        update.setReportingManagerId(0L);
        employeeService.update(1L, update);
        assertThat(employee.getReportingManagerId()).isNull();
    }

    @Test
    void update_rejectsCrossCompanyReportingManager() {
        Company cyond = new Company();
        cyond.setCode("CYOND");
        Company gorle = new Company();
        gorle.setCode("GORLE");
        employee.setCompany(cyond);
        Employee manager = new Employee();
        manager.setId(2L);
        manager.setCompany(gorle);
        manager.setRoleType(RoleType.MANAGER);
        manager.setActive(true);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(employeeRepository.findById(2L)).thenReturn(Optional.of(manager));
        EmployeeRequest update = new EmployeeRequest();
        update.setReportingManagerId(2L);
        assertThatThrownBy(() -> employeeService.update(1L, update))
                .hasMessageContaining("same company");
        verify(employeeRepository, never()).save(any(Employee.class));
    }

    @Test
    void update_preservesAnnualCtcWhenOmittedAndUpdatesWhenProvided() {
        employee.setAnnualCtc(new BigDecimal("1200000"));
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(employeeRepository.save(employee)).thenReturn(employee);
        EmployeeRequest update = new EmployeeRequest();
        employeeService.update(1L, update);
        assertThat(employee.getAnnualCtc()).isEqualByComparingTo("1200000");
        update.setAnnualCtc(new BigDecimal("1500000"));
        employeeService.update(1L, update);
        assertThat(employee.getAnnualCtc()).isEqualByComparingTo("1500000");
    }

    @Test
    void update_updatesEmployee() {

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        when(passwordEncoder.encode("NewPassword@123"))
                .thenReturn("$2a$10$newEncodedPassword");

        when(employeeRepository.save(employee))
                .thenReturn(employee);

        EmployeeRequest updateRequest = new EmployeeRequest();

        updateRequest.setFullName("Alice Updated");
        updateRequest.setEmail("alice.updated@example.com");
        updateRequest.setDepartment("Engineering");
        updateRequest.setDesignation("Senior Software Engineer");
        updateRequest.setBaseSalary(new BigDecimal("65000"));
        updateRequest.setPassword("NewPassword@123");
        updateRequest.setActive(true);

        Employee result = employeeService.update(1L, updateRequest);

        assertThat(result)
                .isSameAs(employee);

        assertThat(employee.getFullName())
                .isEqualTo("Alice Updated");

        assertThat(employee.getEmail())
                .isEqualTo("alice.updated@example.com");

        assertThat(employee.getDepartment())
                .isEqualTo("Engineering");

        assertThat(employee.getDesignation())
                .isEqualTo("Senior Software Engineer");

        assertThat(employee.getBaseSalary())
                .isEqualByComparingTo("65000");

        assertThat(employee.getPassword())
                .isEqualTo("$2a$10$newEncodedPassword");

        verify(employeeRepository)
                .findById(1L);

        verify(passwordEncoder)
                .encode("NewPassword@123");

        verify(employeeRepository)
                .save(employee);
    }

    @Test
    void update_doesNotChangePassword_whenPasswordNotProvided() {

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        when(employeeRepository.save(employee))
                .thenReturn(employee);

        String originalPassword = employee.getPassword();

        EmployeeRequest updateRequest = new EmployeeRequest();
        updateRequest.setFullName("Alice Updated");

        employeeService.update(1L, updateRequest);

        assertThat(employee.getPassword())
                .isEqualTo(originalPassword);

        verify(passwordEncoder, never())
                .encode(anyString());

        verify(employeeRepository)
                .save(employee);
    }

    @Test
    void resetPasswordAndEmail_sendsUniqueTemporaryPasswordBeforeSavingIt() {
        employee.setRoleType(RoleType.EMPLOYEE);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(resendEmailService.sendTextEmail(
                eq("alice@example.com"),
                eq("Your NexusHR temporary password"),
                anyString()
        )).thenReturn("email-id");
        when(passwordEncoder.encode(anyString())).thenReturn("encoded-reset-password");

        employeeService.resetPasswordAndEmail(1L);

        assertThat(employee.getPassword()).isEqualTo("encoded-reset-password");
        assertThat(employee.isPasswordChangeRequired()).isTrue();

        verify(resendEmailService).sendTextEmail(
                eq("alice@example.com"),
                eq("Your NexusHR temporary password"),
                argThat(body ->
                        body.contains("Login Email: alice@example.com")
                                && body.contains("Temporary Password:")
                                && body.contains("https://hr.cyond.com/employee-login")
                                && body.contains("create your own new password.")
                )
        );
        verify(passwordEncoder).encode(anyString());
        verify(employeeRepository).save(employee);
    }

    @Test
    void resetPasswordAndEmail_doesNotChangePasswordWhenEmailIsSkipped() {
        employee.setRoleType(RoleType.EMPLOYEE);
        String originalPassword = employee.getPassword();

        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(resendEmailService.sendTextEmail(
                anyString(), anyString(), anyString()
        )).thenReturn("skipped");

        assertThatThrownBy(() -> employeeService.resetPasswordAndEmail(1L))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(502)
                );

        assertThat(employee.getPassword()).isEqualTo(originalPassword);
        verify(passwordEncoder, never()).encode(anyString());
        verify(employeeRepository, never()).save(any(Employee.class));
    }

    @Test
    void resetPasswordAndEmail_doesNotChangePasswordWhenEmailSendingFails() {
        employee.setRoleType(RoleType.EMPLOYEE);
        String originalPassword = employee.getPassword();

        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(resendEmailService.sendTextEmail(
                anyString(), anyString(), anyString()
        )).thenThrow(new IllegalStateException("Email provider unavailable"));

        assertThatThrownBy(() -> employeeService.resetPasswordAndEmail(1L))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(502)
                );

        assertThat(employee.getPassword()).isEqualTo(originalPassword);
        verify(passwordEncoder, never()).encode(anyString());
        verify(employeeRepository, never()).save(any(Employee.class));
    }
    @Test
    void fixedManagementPasswordsCannotBeChanged() {
        employee.setRoleType(RoleType.HR);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));

        assertThatThrownBy(() -> employeeService.changeOwnPassword(1L, "NewPassword@123"))
                .hasMessageContaining("fixed password");
        verify(passwordEncoder, never()).encode(anyString());
        verify(employeeRepository, never()).save(any(Employee.class));
    }

    @Test
    void fixedManagementLoginCannotBeUpdated() {
        employee.setRoleType(RoleType.SUPER_ADMIN);
        employee.setEmployeeCode("310310");
        employee.setEmail("admin@gorlegroup.com");
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        EmployeeRequest request = new EmployeeRequest();
        request.setEmployeeCode("different-code");
        request.setEmail("different@example.com");
        request.setPassword("Different@123");

        assertThatThrownBy(() -> employeeService.update(1L, request))
                .hasMessageContaining("identity is fixed");
        verify(employeeRepository, never()).save(any(Employee.class));
    }

    @Test
    void emailedPasswordBecomesTheEmployeeSignInPassword() {
        employee.setRoleType(RoleType.EMPLOYEE);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(passwordEncoder.encode("AbC1234567")).thenReturn("encoded-email-password");

        employeeService.storeEmailedPassword(1L, "AbC1234567");

        assertThat(employee.getPassword()).isEqualTo("encoded-email-password");
        assertThat(employee.isPasswordChangeRequired()).isTrue();
    }

    @Test
    void delete_removesEmployeeAndRelatedRows() {

        employee.setRoleType(RoleType.EMPLOYEE);
        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));
        when(entityManager.createNativeQuery(anyString())).thenReturn(nativeQuery);
        when(nativeQuery.setParameter(anyString(), any())).thenReturn(nativeQuery);

        employeeService.delete(1L);

        verify(employeeRepository).deleteById(1L);
        verify(entityManager, atLeastOnce()).createNativeQuery(anyString());
        verify(entityManager).flush();
        verify(entityManager).clear();
    }
}
