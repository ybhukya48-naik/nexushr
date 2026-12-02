import org.apache.poi.ss.usermodel.*;
import java.io.FileInputStream;
import java.util.Locale;

public class InspectAllSalarySheets {
    public static void main(String[] args) throws Exception {
        try (FileInputStream in = new FileInputStream("GGEA-CYOND-SALARIES-2026.xlsx");
             Workbook wb = WorkbookFactory.create(in)) {

            DataFormatter formatter = new DataFormatter(Locale.US);
            FormulaEvaluator evaluator =
                wb.getCreationHelper().createFormulaEvaluator();

            for (Sheet sheet : wb) {
                System.out.println("\n========== SHEET: " +
                    sheet.getSheetName() + " ==========");

                for (Row row : sheet) {
                    StringBuilder values = new StringBuilder();
                    boolean relevant = false;

                    for (Cell cell : row) {
                        String value;
                        try {
                            value = formatter.formatCellValue(cell, evaluator);
                        } catch (Exception ex) {
                            value = formatter.formatCellValue(cell);
                        }

                        if (value == null || value.trim().isEmpty()) {
                            continue;
                        }

                        String lower = value.toLowerCase(Locale.ROOT);

                        if (lower.contains("srinivas") ||
                            lower.contains("sharanya") ||
                            lower.contains("nasara") ||
                            lower.contains("final pay") ||
                            lower.contains("gross salary") ||
                            lower.contains("earned gross") ||
                            lower.contains("net salary") ||
                            lower.contains("basic salary") ||
                            lower.contains("working days") ||
                            lower.equals("ctc")) {
                            relevant = true;
                        }

                        if (values.length() > 0) {
                            values.append(" | ");
                        }

                        values.append(cell.getAddress().formatAsString())
                              .append("=")
                              .append(value);
                    }

                    if (relevant && values.length() > 0) {
                        System.out.println("ROW " +
                            (row.getRowNum() + 1) + ": " + values);
                    }
                }
            }
        }
    }
}
