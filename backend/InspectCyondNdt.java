import org.apache.poi.ss.usermodel.*;
import java.io.*;

public class InspectCyondNdt {
    public static void main(String[] args) throws Exception {
        try (InputStream in = new FileInputStream("GGEA-CYOND-SALARIES-2026.xlsx");
             Workbook wb = WorkbookFactory.create(in)) {

            Sheet s = wb.getSheet("CYOND NDT");
            if (s == null) {
                System.out.println("CYOND NDT sheet not found");
                return;
            }

            DataFormatter formatter = new DataFormatter();
            FormulaEvaluator evaluator =
                wb.getCreationHelper().createFormulaEvaluator();

            for (int r = 0; r <= Math.min(s.getLastRowNum(), 14); r++) {
                Row row = s.getRow(r);
                if (row == null) continue;

                System.out.println("\nROW " + (r + 1) + ":");

                for (int c = 0; c < row.getLastCellNum(); c++) {
                    Cell cell = row.getCell(c);
                    if (cell == null) continue;

                    String value = formatter.formatCellValue(cell, evaluator);
                    if (!value.trim().isEmpty()) {
                        System.out.printf("%s (index %d) = %s%n",
                            cell.getAddress().formatAsString(), c, value);
                    }
                }
            }
        }
    }
}
