package com.zidio.nexushr;

import org.apache.poi.ss.usermodel.*;
import java.io.FileInputStream;

public class ExcelInspect {
    public static void main(String[] args) throws Exception {
        try (FileInputStream input = new FileInputStream("nexushr-dashboard.xlsx");
             Workbook workbook = WorkbookFactory.create(input)) {

            System.out.println("SHEETS:");

            for (Sheet sheet : workbook) {
                System.out.println(
                    "- " + sheet.getSheetName()
                    + " | rows=" + sheet.getLastRowNum()
                    + " | columns=" + sheet.getRow(0).getLastCellNum()
                );

                for (int i = 0; i <= Math.min(sheet.getLastRowNum(), 14); i++) {
                    Row row = sheet.getRow(i);
                    if (row == null) continue;

                    System.out.print("ROW " + (i + 1) + ": ");

                    for (Cell cell : row) {
                        System.out.print(
                            "[" + cell.getColumnIndex() + "]="
                            + cell.toString()
                            + " | "
                        );
                    }

                    System.out.println();
                }

                System.out.println();
            }
        }
    }
}
