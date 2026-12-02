package com.zidio.nexushr.security;

import com.zidio.nexushr.domain.Employee;
import com.zidio.nexushr.domain.EmployeeLifecycleStatus;

import java.util.List;

public final class EmployeeAccountChooser {

    private EmployeeAccountChooser() {
    }

    public static Employee choose(List<Employee> matches, String preferredRole) {
        Employee best = null;
        int bestScore = Integer.MIN_VALUE;
        if (matches == null) {
            return null;
        }
        for (Employee employee : matches) {
            if (employee == null) {
                continue;
            }
            int score = score(employee, preferredRole);
            long id = employee.getId() == null ? Long.MIN_VALUE : employee.getId();
            long bestId = best == null || best.getId() == null ? Long.MIN_VALUE : best.getId();
            if (best == null || score > bestScore || (score == bestScore && id > bestId)) {
                best = employee;
                bestScore = score;
            }
        }
        return best;
    }

    private static int score(Employee employee, String preferredRole) {
        int score = 0;
        EmployeeLifecycleStatus life = employee.getLifecycleStatus();
        if (employee.isActive()
                && life != EmployeeLifecycleStatus.OFFBOARDED
                && life != EmployeeLifecycleStatus.OFFBOARDING) {
            score += 100;
        }
        if (preferredRole != null
                && employee.getRoleType() != null
                && preferredRole.equalsIgnoreCase(employee.getRoleType().name())) {
            score += 20;
        }
        return score;
    }
}
