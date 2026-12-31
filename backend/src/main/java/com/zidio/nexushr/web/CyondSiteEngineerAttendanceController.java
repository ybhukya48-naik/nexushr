package com.zidio.nexushr.web;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zidio.nexushr.service.CyondSiteEngineerAttendanceService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/cyond-site-engineer-attendance")
@PreAuthorize("hasAnyRole('HR', 'ADMIN', 'SUPER_ADMIN')")
public class CyondSiteEngineerAttendanceController {

    private final CyondSiteEngineerAttendanceService attendanceService;

    public CyondSiteEngineerAttendanceController(
            CyondSiteEngineerAttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @GetMapping
    public ObjectNode getMonthlyAttendance(
            @RequestParam String month) {
        try {
            return attendanceService.getMonthlyAttendance(month);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, exception.getMessage());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
        }
    }
}
