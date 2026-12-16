package com.zidio.nexushr.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zidio.nexushr.domain.AttendanceRecord;
import com.zidio.nexushr.security.JwtTokenService;
import com.zidio.nexushr.security.AuthorizationService;
import com.zidio.nexushr.security.SecurityConfig;
import com.zidio.nexushr.service.AttendanceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AttendanceController.class)
@Import(SecurityConfig.class)
class AttendanceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AttendanceService attendanceService;

    @MockitoBean
    private JwtTokenService jwtTokenService;

    @MockitoBean(name = "authorizationService")
    private AuthorizationService authorizationService;

    @Test
    @WithMockUser(username = "manager@example.com", roles = "MANAGER")
    void teamTodayReturnsOnlyAuthorizedAttendanceWithoutEmployeeDetails() throws Exception {
        com.zidio.nexushr.domain.Employee report = new com.zidio.nexushr.domain.Employee();
        report.setId(2L);
        report.setEmail("report@example.com");
        report.setBaseSalary(java.math.BigDecimal.TEN);
        com.zidio.nexushr.domain.Employee unrelated = new com.zidio.nexushr.domain.Employee();
        unrelated.setId(3L);
        AttendanceRecord visible = new AttendanceRecord();
        visible.setEmployee(report);
        visible.setCheckInTime(java.time.LocalDateTime.of(2026, 9, 1, 9, 0));
        AttendanceRecord hidden = new AttendanceRecord();
        hidden.setEmployee(unrelated);
        when(authorizationService.authenticatedEmployeeId(any())).thenReturn(1L);
        when(authorizationService.canSeeEmployee(eq(report), any())).thenReturn(true);
        when(attendanceService.listByDate(any())).thenReturn(List.of(visible, hidden));
        mockMvc.perform(get("/api/v1/attendance/team-today"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].employeeId").value(2))
                .andExpect(jsonPath("$[0].employee").doesNotExist());
    }

    @Test
    @WithMockUser(username = "manager@example.com", roles = "MANAGER")
    void managerCannotAccessCompanyWideAttendanceOrImport() throws Exception {
        mockMvc.perform(get("/api/v1/attendance/metrics").param("date", "2026-09-01"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/attendance/daily-counts"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/attendance/import-paste")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "employee@example.com", roles = "EMPLOYEE")
    void lunchEndpointsAlwaysUseTheAuthenticatedEmployee() throws Exception {
        when(attendanceService.findEmployeeIdByUsername("employee@example.com")).thenReturn(100L);
        when(attendanceService.lunch(100L, true)).thenReturn(new AttendanceRecord());
        when(attendanceService.lunch(100L, false)).thenReturn(new AttendanceRecord());
        mockMvc.perform(post("/api/v1/attendance/lunch/start").param("employeeId", "101"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/attendance/lunch/end").param("employeeId", "101"))
                .andExpect(status().isOk());
        verify(attendanceService).lunch(100L, true);
        verify(attendanceService).lunch(100L, false);
    }

    @Test
    @WithMockUser(username = "employee@example.com", roles = "EMPLOYEE")
    void checkIn_returnsCreatedAttendance() throws Exception {

        AttendanceRecord record = new AttendanceRecord();
        record.setId(1L);
        record.setWorkMinutes(0);

        when(attendanceService.findEmployeeIdByUsername(
                "employee@example.com"))
                .thenReturn(100L);

        when(attendanceService.findEmployeeIdIfPresent(
                "employee@example.com"))
                .thenReturn(100L);

        when(attendanceService.checkIn(eq(100L), eq(100L), eq(false), nullable(Double.class), nullable(Double.class), nullable(Double.class)))
                .thenReturn(record);

        mockMvc.perform(
                post("/api/v1/attendance/check-in")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(1))
        .andExpect(jsonPath("$.workMinutes").value(0));
    }

    @Test
    @WithMockUser(username = "employee@example.com", roles = "EMPLOYEE")
    void checkOut_returnsUpdatedAttendance() throws Exception {

        AttendanceRecord record = new AttendanceRecord();
        record.setId(1L);
        record.setWorkMinutes(480);

        when(attendanceService.findEmployeeIdByUsername(
                "employee@example.com"))
                .thenReturn(100L);

        when(attendanceService.findEmployeeIdIfPresent(
                "employee@example.com"))
                .thenReturn(100L);

        when(attendanceService.checkOut(100L, 100L, false, false))
                .thenReturn(record);

        mockMvc.perform(
                post("/api/v1/attendance/check-out")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(1))
        .andExpect(jsonPath("$.workMinutes").value(480));
    }

    @Test
    @WithMockUser(username = "employee@example.com", roles = "EMPLOYEE")
    void checkIn_fromPhone_isForbidden() throws Exception {
        mockMvc.perform(
                post("/api/v1/attendance/check-in")
                        .header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) Mobile")
        )
        .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "employee@example.com", roles = "EMPLOYEE")
    void biometricCheckIn_isAllowedForEmployee() throws Exception {

        AttendanceRecord record = new AttendanceRecord();
        record.setId(2L);

        when(attendanceService.findEmployeeIdByUsername(
                "employee@example.com"))
                .thenReturn(100L);

        when(attendanceService.biometricCheckIn(100L))
                .thenReturn(record);

        mockMvc.perform(
                post("/api/v1/attendance/biometric/check-in")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(2));
    }

    @Test
    @WithMockUser(username = "employee@example.com", roles = "EMPLOYEE")
    void biometricCheckOut_isAllowedForEmployee() throws Exception {

        AttendanceRecord record = new AttendanceRecord();
        record.setId(3L);

        when(attendanceService.findEmployeeIdByUsername(
                "employee@example.com"))
                .thenReturn(100L);

        when(attendanceService.biometricCheckOut(100L))
                .thenReturn(record);

        mockMvc.perform(
                post("/api/v1/attendance/biometric/check-out")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(3));
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void manualCreate_isForbiddenForEmployee() throws Exception {

        mockMvc.perform(
                post("/api/v1/attendance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        )
        .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void listByDate_isForbiddenForEmployee() throws Exception {

        mockMvc.perform(
                get("/api/v1/attendance")
                        .param("date", "2026-07-01")
        )
        .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void listByEmployee_isForbiddenForEmployee() throws Exception {

        when(authorizationService.isEmployeeSelfOrManagement(eq(100L), any()))
                .thenReturn(false);

        mockMvc.perform(
                get("/api/v1/attendance/employee/100")
        )
        .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "HR")
    void manualCreate_isAllowedForHr() throws Exception {

        AttendanceRecord record = new AttendanceRecord();
        record.setId(10L);
        record.setWorkMinutes(480);

        when(attendanceService.create(any(AttendanceRecord.class)))
                .thenReturn(record);

        mockMvc.perform(
                post("/api/v1/attendance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(10));
    }

    @Test
    @WithMockUser(roles = "HR")
    void listByDate_isAllowedForHr() throws Exception {

        AttendanceRecord record = new AttendanceRecord();
        record.setId(20L);

        when(authorizationService.canSeeEmployee(any(), any())).thenReturn(true);
        when(attendanceService.listByDate(
                eq(LocalDate.of(2026, 7, 1))))
                .thenReturn(List.of(record));

        mockMvc.perform(
                get("/api/v1/attendance")
                        .param("date", "2026-07-01")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(20));
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void listByEmployee_isAllowedForManager() throws Exception {

        when(authorizationService.isEmployeeSelfOrManagement(eq(100L), any()))
                .thenReturn(true);

        AttendanceRecord record = new AttendanceRecord();
        record.setId(30L);

        when(attendanceService.listByEmployee(anyLong()))
                .thenReturn(List.of(record));

        mockMvc.perform(
                get("/api/v1/attendance/employee/100")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(30));
    }
}
