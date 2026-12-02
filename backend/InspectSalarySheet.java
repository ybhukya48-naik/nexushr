import org.apache.poi.ss.usermodel.*;
import java.io.*;

public class InspectSalarySheet {
    public static void main(String[] args) throws Exception {
        try (InputStream in = new FileInputStream("GGEA-CYOND-SALARIES-2026.xlsx");
             Workbook wb = WorkbookFactory.create(in)) {

            Sheet s = wb.getSheet("Employs Salaris");

            for (int i = 0; i <= s.getLastRowNum(); i++) {
                Row r = s.getRow(i);
                if (r == null) continue;

                StringBuilder out = new StringBuilder();
                out.append("ROW ").append(i + 1).append(": ");

                for (int c = 0; c <= 5; c++) {
                    Cell cell = r.getCell(c);
                    out.append("[")
                       .append(c)
                       .append("=")
                       .append(cell == null ? "" : cell.toString())
                       .append("] ");
                }

                System.out.println(out);
            }
        }
    }
}
