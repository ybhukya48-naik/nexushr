package com.zidio.nexushr.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.repository.EmployeeRepository;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class CyondSiteEngineerAttendanceService {

    private static final String API_URL =
            "https://cyond.backend.cyond.com/integrations/hr/v1";

    private static final Set<String> ROSTER_NAMES = Set.of(
            "pavan",
            "abid",
            "kurakusudheerkumar",
            "sitharamchouhan",
            "ranganath",
            "venkateshcyond",
            "mohammedmohsin"
    );

    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    public CyondSiteEngineerAttendanceService(
            EmployeeRepository employeeRepository,
            ObjectMapper objectMapper,
            Environment environment) {
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
        this.environment = environment;
    }

    public ObjectNode getMonthlyAttendance(String month) {
        if (month == null || !month.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new IllegalArgumentException("Month must use YYYY-MM format.");
        }

        String token = environment.getProperty("CYOND_SITE_ENGINEER_API_TOKEN");
        if (token == null || token.isBlank()) {
            throw new IllegalStateException(
                    "CYOND Site Engineer API token is not configured.");
        }

        JsonNode response = RestClient.builder()
                .baseUrl(API_URL)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .build()
                .get()
                .uri(uriBuilder -> uriBuilder
                        .path("/engineer-attendance")
                        .queryParam("month", month)
                        .build())
                .retrieve()
                .body(JsonNode.class);

        if (response == null || !response.path("success").asBoolean(false)) {
            throw new IllegalStateException(
                    "CYOND attendance API returned an unsuccessful response.");
        }

        List<Employee> cyondEmployees = employeeRepository.findAll().stream()
                .filter(employee -> employee.getCompany() != null)
                .filter(employee -> "CYOND".equalsIgnoreCase(
                        employee.getCompany().getCode()))
                .toList();

        ObjectNode result = objectMapper.createObjectNode();
        result.put("success", true);
        result.put("month", response.path("month").asText(month));
        result.put("timezone", response.path("timezone").asText(""));
        result.put("monthComplete",
                response.path("month_complete").asBoolean(false));

        ArrayNode filteredEngineers = result.putArray("engineers");
        Set<Long> matchedEmployeeIds = new HashSet<>();

        long totalActualMinutes = 0;
        long totalCreditedMinutes = 0;

        JsonNode engineers = response.path("engineers");

        if (engineers.isArray()) {
            for (JsonNode engineer : engineers) {
                String apiName = normalize(engineer.path("name").asText(""));

                if (!ROSTER_NAMES.contains(apiName)) {
                    continue;
                }

                Employee matchedEmployee = matchEmployee(engineer, cyondEmployees);

                if (matchedEmployee == null
                        || !matchedEmployeeIds.add(matchedEmployee.getId())) {
                    continue;
                }

                ObjectNode item = ((ObjectNode) engineer).deepCopy();

                long engineerActual = 0;
                long engineerCredited = 0;

                JsonNode days = engineer.path("days");

                if (days.isArray()) {
                    ArrayNode updatedDays = objectMapper.createArrayNode();

                    for (JsonNode day : days) {
                        ObjectNode daily = day.deepCopy();

                        long actualMinutes = calculateActualMinutes(
                                day.path("attendance_sessions"));

                        long creditedMinutes = Math.max(
                                0,
                                day.path("credited_working_minutes").asLong(0));

                        daily.put("actual_working_minutes", actualMinutes);
                        daily.put("actual_working_hours",
                                actualMinutes / 60.0);
                        daily.put("credited_working_minutes",
                                creditedMinutes);
                        daily.put("credited_working_hours",
                                creditedMinutes / 60.0);

                        engineerActual += actualMinutes;
                        engineerCredited += creditedMinutes;

                        updatedDays.add(daily);
                    }

                    item.set("days", updatedDays);
                }

                item.put("monthlyActualWorkingMinutes", engineerActual);
                item.put("monthlyActualWorkingHours",
                        engineerActual / 60.0);
                item.put("monthlyCreditedWorkingMinutes", engineerCredited);
                item.put("monthlyCreditedWorkingHours",
                        engineerCredited / 60.0);

                item.put("nexusEmployeeId", matchedEmployee.getId());
                item.put("nexusEmployeeCode",
                        matchedEmployee.getEmployeeCode() == null
                                ? "" : matchedEmployee.getEmployeeCode());
                item.put("nexusEmployeeName",
                        matchedEmployee.getFullName() == null
                                ? "" : matchedEmployee.getFullName());

                totalActualMinutes += engineerActual;
                totalCreditedMinutes += engineerCredited;

                filteredEngineers.add(item);
            }
        }

        result.put("engineerCount", filteredEngineers.size());
        result.put("totalActualWorkingMinutes", totalActualMinutes);
        result.put("totalActualWorkingHours", totalActualMinutes / 60.0);
        result.put("totalCreditedWorkingMinutes", totalCreditedMinutes);
        result.put("totalCreditedWorkingHours", totalCreditedMinutes / 60.0);

        return result;
    }

    private long calculateActualMinutes(JsonNode sessions) {
        if (!sessions.isArray()) {
            return 0;
        }

        long total = 0;

        for (JsonNode session : sessions) {
            total += Math.max(0, session.path("minutes").asLong(0));
        }

        return total;
    }

    private Employee matchEmployee(JsonNode engineer, List<Employee> employees) {
        String email = normalize(engineer.path("email").asText(""));
        String phone = digits(engineer.path("phone").asText(""));
        String apiName = normalize(engineer.path("name").asText(""));

        if (!email.isBlank()) {
            for (Employee employee : employees) {
                if (email.equals(normalize(employee.getEmail()))) {
                    return employee;
                }
            }
        }

        if (!phone.isBlank()) {
            for (Employee employee : employees) {
                if (phone.equals(digits(employee.getPhone()))) {
                    return employee;
                }
            }
        }

        for (Employee employee : employees) {
            String employeeName = normalize(employee.getFullName());

            boolean verifiedAlias =
                    ("sitharamchouhan".equals(apiName)
                            && "sitharam".equals(employeeName))
                    || ("kurakusudheerkumar".equals(apiName)
                            && "sudheer".equals(employeeName));

            if (verifiedAlias
                    || apiName.equals(employeeName)
                    || (!employeeName.isBlank()
                    && employeeName.contains(apiName))) {
                return employee;
            }
        }

        return null;
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }

        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]", "");
    }

    private static String digits(String value) {
        String result = value == null
                ? "" : value.replaceAll("[^0-9]", "");

        return result.length() > 10
                ? result.substring(result.length() - 10) : result;
    }
}
