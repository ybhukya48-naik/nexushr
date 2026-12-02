import org.apache.poi.ss.usermodel.*;
import java.io.FileInputStream;

public class ListSalarySheets {
    public static void main(String[] args) throws Exception {
        try (FileInputStream in = new FileInputStream("GGEA-CYOND-SALARIES-2026.xlsx");
             Workbook wb = WorkbookFactory.create(in)) {
            for (Sheet s : wb) {
                System.out.println(s.getSheetName() + " | rows=" + (s.getLastRowNum() + 1));
            }
        }
    }
}
