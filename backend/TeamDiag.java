import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

public class TeamDiag {
    public static void main(String[] args) throws Exception {
        Map<String, String> env = new HashMap<>();
        for (String line : Files.readAllLines(Path.of(".env"))) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                env.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        String url = env.get("DB_URL");
        if (url != null && url.startsWith("jdbc:postgresql://") && !url.contains("sslmode")) {
            url = url + (url.contains("?") ? "&" : "?") + "sslmode=require";
        }
        try (Connection connection = DriverManager.getConnection(url, env.get("DB_USER"), env.get("DB_PASSWORD"));
             Statement statement = connection.createStatement()) {
            System.out.println("--- managers and report counts ---");
            try (ResultSet rows = statement.executeQuery("""
                    SELECT m.employee_code, m.full_name, m.email, c.code,
                           COUNT(r.id) AS reports
                    FROM employees m
                    LEFT JOIN companies c ON c.id = m.company_id
                    LEFT JOIN employees r ON r.reporting_manager_id = m.id
                         AND COALESCE(r.active, true) = true
                    WHERE m.role_type = 'MANAGER' AND COALESCE(m.active, true) = true
                    GROUP BY m.id, m.employee_code, m.full_name, m.email, c.code
                    ORDER BY c.code, m.full_name
                    """)) {
                while (rows.next()) {
                    System.out.println(rows.getString("code") + " " + rows.getString("employee_code")
                            + " " + rows.getString("full_name") + " email=" + rows.getString("email")
                            + " reports=" + rows.getInt("reports"));
                }
            }
            System.out.println("--- employees without manager ---");
            try (ResultSet rows = statement.executeQuery("""
                    SELECT c.code, COUNT(*) 
                    FROM employees e
                    LEFT JOIN companies c ON c.id = e.company_id
                    WHERE e.role_type = 'EMPLOYEE' AND COALESCE(e.active, true) = true
                      AND e.reporting_manager_id IS NULL
                    GROUP BY c.code
                    """)) {
                while (rows.next()) {
                    System.out.println(rows.getString(1) + " unassigned=" + rows.getInt(2));
                }
            }
            System.out.println("--- email kinds ---");
            try (ResultSet rows = statement.executeQuery("""
                    SELECT role_type,
                           COUNT(*) FILTER (WHERE email ~* '@(gmail|yahoo|outlook|hotmail)\\.') AS personal,
                           COUNT(*) FILTER (WHERE email ~* '@(cyond|gorlegroup|gorle)\\.') AS company,
                           COUNT(*) FILTER (WHERE email ~* '^[0-9]+@') AS code_mailbox,
                           COUNT(*) AS total
                    FROM employees
                    WHERE COALESCE(active, true) = true
                    GROUP BY role_type
                    ORDER BY role_type
                    """)) {
                while (rows.next()) {
                    System.out.println(rows.getString(1) + " personal=" + rows.getInt(2)
                            + " company=" + rows.getInt(3) + " codeMailbox=" + rows.getInt(4)
                            + " total=" + rows.getInt(5));
                }
            }
        }
    }
}
