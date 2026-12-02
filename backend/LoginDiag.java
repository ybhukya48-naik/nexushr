import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;

public class LoginDiag {
    public static void main(String[] args) throws Exception {
        Map<String, String> env = new HashMap<>();
        for (String line : Files.readAllLines(Path.of(".env"))) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                env.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String url = env.get("DB_URL");
        if (url != null && url.startsWith("jdbc:postgresql://") && !url.contains("sslmode")) {
            url = url + (url.contains("?") ? "&" : "?") + "sslmode=require";
        }
        try (Connection connection = DriverManager.getConnection(url, env.get("DB_USER"), env.get("DB_PASSWORD"))) {
            String sql = """
                    SELECT e.id, e.employee_code, e.full_name, e.email, e.role_type, e.active,
                           e.lifecycle_status, e.password, e.password_change_required, c.code
                    FROM employees e
                    LEFT JOIN companies c ON c.id = e.company_id
                    WHERE e.role_type IN ('HR', 'ADMIN', 'SUPER_ADMIN', 'MANAGER')
                       OR e.employee_code IN ('310304', '310310')
                       OR lower(e.email) IN ('hr@gorlegroup.com', 'hr@cyond.com')
                    ORDER BY e.role_type, e.id
                    """;
            try (PreparedStatement statement = connection.prepareStatement(sql);
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String hash = rows.getString("password");
                    String hr = matches(encoder, "Hr@1234", hash) ? "hr-pass" : "no-hr-pass";
                    String admin = matches(encoder, "Super@1234", hash) ? "admin-pass" : "no-admin-pass";
                    String unset = hash == null || hash.isBlank() || hash.startsWith("$2a$10$N.zmdr9k7uOCQb376NoUnu")
                            ? "unset-or-placeholder" : "hash-set";
                    System.out.println(
                            rows.getLong("id") + " code=" + rows.getString("employee_code")
                                    + " role=" + rows.getString("role_type")
                                    + " active=" + rows.getBoolean("active")
                                    + " life=" + rows.getString("lifecycle_status")
                                    + " company=" + rows.getString("code")
                                    + " email=" + rows.getString("email")
                                    + " name=" + rows.getString("full_name")
                                    + " change=" + rows.getBoolean("password_change_required")
                                    + " " + unset + " " + hr + " " + admin
                    );
                }
            }
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT role_type,
                           COUNT(*) AS total,
                           COUNT(*) FILTER (WHERE email IS NULL OR btrim(email) = '') AS no_email,
                           COUNT(*) FILTER (WHERE password IS NULL OR btrim(password) = '' OR password LIKE '$2a$10$N.zmdr9k7uOCQb376NoUnu%') AS no_password
                    FROM employees
                    WHERE COALESCE(active, true) = true
                    GROUP BY role_type
                    ORDER BY role_type
                    """);
                 ResultSet rows = statement.executeQuery()) {
                System.out.println("--- role summary ---");
                while (rows.next()) {
                    System.out.println(rows.getString(1) + " total=" + rows.getInt(2)
                            + " noEmail=" + rows.getInt(3) + " noPassword=" + rows.getInt(4));
                }
            }
        }
    }

    private static boolean matches(BCryptPasswordEncoder encoder, String raw, String hash) {
        if (hash == null || hash.isBlank() || !hash.startsWith("$2")) {
            return false;
        }
        try {
            return encoder.matches(raw, hash);
        } catch (RuntimeException ex) {
            return false;
        }
    }
}
