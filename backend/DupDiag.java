import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

public class DupDiag {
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
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT lower(trim(email)) AS email, COUNT(*) AS n,
                            string_agg(employee_code || ':' || role_type, ',') AS who
                     FROM employees
                     WHERE email IS NOT NULL AND btrim(email) <> ''
                     GROUP BY lower(trim(email))
                     HAVING COUNT(*) > 1
                     ORDER BY n DESC
                     """)) {
            int count = 0;
            while (rows.next()) {
                count++;
                System.out.println(rows.getString("email") + " n=" + rows.getInt("n") + " " + rows.getString("who"));
            }
            System.out.println("duplicateEmails=" + count);
        }
    }
}
