package com.zidio.nexushr.web.dto;

import com.zidio.nexushr.domain.RoleType;

import java.math.BigDecimal;
import java.time.LocalDate;

public class EmployeeRequest {

    private String employeeCode;
    private String fullName;
    private String email;
    private String phone;
    private String accountNumber;
    private String password;
    private RoleType roleType;
    private String department;
    private String designation;
    private LocalDate joiningDate;
    private BigDecimal baseSalary;
    private BigDecimal annualCtc;
    private Boolean active;

    private String companyCode;
    private Boolean siteVisitor;
    private Long reportingManagerId;
    private Boolean starterAccount;
    private String team;

        public String getCompanyCode() {
        return companyCode;
    }

    public void setCompanyCode(String companyCode) {
        this.companyCode = companyCode;
    }

    public String getEmployeeCode() {
        return employeeCode;
    }

    public void setEmployeeCode(String employeeCode) {
        this.employeeCode = employeeCode;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public void setAccountNumber(String accountNumber) {
        this.accountNumber = accountNumber;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public RoleType getRoleType() {
        return roleType;
    }

    public void setRoleType(RoleType roleType) {
        this.roleType = roleType;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public String getDesignation() {
        return designation;
    }

    public void setDesignation(String designation) {
        this.designation = designation;
    }

    public LocalDate getJoiningDate() {
        return joiningDate;
    }

    public void setJoiningDate(LocalDate joiningDate) {
        this.joiningDate = joiningDate;
    }

    public BigDecimal getBaseSalary() {
        return baseSalary;
    }

    public BigDecimal getAnnualCtc() {
        return annualCtc;
    }

    public void setAnnualCtc(BigDecimal annualCtc) {
        this.annualCtc = annualCtc;
    }

    public void setBaseSalary(BigDecimal baseSalary) {
        this.baseSalary = baseSalary;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public Boolean getSiteVisitor() {
        return siteVisitor;
    }

    public void setSiteVisitor(Boolean siteVisitor) {
        this.siteVisitor = siteVisitor;
    }

    public Long getReportingManagerId() {
        return reportingManagerId;
    }

    public void setReportingManagerId(Long reportingManagerId) {
        this.reportingManagerId = reportingManagerId;
    }

    public Boolean getStarterAccount() {
        return starterAccount;
    }

    public void setStarterAccount(Boolean starterAccount) {
        this.starterAccount = starterAccount;
    }

    public String getTeam() {
        return team;
    }

    public void setTeam(String team) {
        this.team = team;
    }
}
