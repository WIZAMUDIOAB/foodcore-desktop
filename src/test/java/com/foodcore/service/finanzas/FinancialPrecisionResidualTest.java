package com.foodcore.service.finanzas;

import com.foodcore.util.ChartDataAdapter;
import com.foodcore.util.ExcelMoneyCellWriter;
import com.foodcore.util.MoneyFormatter;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas de regresión y precisión monetaria para utilidades P2 (PR-35 / F-FIN-004, 006, 014..020).
 */
class FinancialPrecisionResidualTest {

    @Test
    @DisplayName("MoneyFormatter formatea importes exactos sin conversión previa a double")
    void moneyFormatterNormalizaYFormateaExacto() {
        assertEquals("S/ 0.30", MoneyFormatter.formatSoles(new BigDecimal("0.10").add(new BigDecimal("0.20"))));
        assertEquals("S/ 19.99", MoneyFormatter.formatSoles(new BigDecimal("19.99")));
        assertEquals("S/ 20.00", MoneyFormatter.formatSoles(new BigDecimal("19.995")));
        assertEquals("S/ 12345.67", MoneyFormatter.formatSoles(new BigDecimal("12345.67")));
        assertEquals("S/ 0.00", MoneyFormatter.formatSoles(null));
    }

    @Test
    @DisplayName("ExcelMoneyCellWriter.writeScaled normaliza escala variable y rechaza celda nula o escala negativa")
    void excelMoneyCellWriterWriteScaledRespetaEscala() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Datos");
            Row row = sheet.createRow(0);
            Cell c2 = row.createCell(0);
            Cell c4 = row.createCell(1);
            Cell cNull = row.createCell(2);

            ExcelMoneyCellWriter.writeScaled(c2, new BigDecimal("19.995"), 2);
            ExcelMoneyCellWriter.writeScaled(c4, new BigDecimal("12.34564"), 4);
            ExcelMoneyCellWriter.writeScaled(cNull, null, 2);

            assertEquals(20.00, c2.getNumericCellValue(), 1e-9);
            assertEquals(12.3456, c4.getNumericCellValue(), 1e-9);
            assertEquals(0.0, cNull.getNumericCellValue(), 1e-9);
            assertThrows(NullPointerException.class,
                    () -> ExcelMoneyCellWriter.writeScaled(null, BigDecimal.ONE, 2));
            assertThrows(IllegalArgumentException.class,
                    () -> ExcelMoneyCellWriter.writeScaled(c2, BigDecimal.ONE, -1));
        }
    }

    @Test
    @DisplayName("ChartDataAdapter construye PieChart y XYChart preservando BigDecimal y normalización")
    void chartDataAdapterPreservaEscalaExacta() {
        PieChart.Data pie = ChartDataAdapter.pieSlice("Yape", new BigDecimal("19.995"));
        assertEquals("Yape", pie.getName());
        assertEquals(20.00, pie.getPieValue(), 1e-9);

        PieChart.Data pieNull = ChartDataAdapter.pieSlice("Nulo", null);
        assertEquals(0.00, pieNull.getPieValue(), 1e-9);

        XYChart.Data<String, Number> point = ChartDataAdapter.xyPoint("2026-11", new BigDecimal("12345.674"));
        assertEquals("2026-11", point.getXValue());
        assertInstanceOf(BigDecimal.class, point.getYValue());
        assertEquals(new BigDecimal("12345.67"), point.getYValue());
    }

    @Test
    @DisplayName("Los 9 componentes refactorizados en PR-35 no invocan .doubleValue() directamente")
    void archivosRefactoreadosSinDoubleValueDirecto() throws IOException {
        List<Path> objetivos = List.of(
                Path.of("src", "main", "java", "com", "foodcore", "api", "KdsController.java"),
                Path.of("src", "main", "java", "com", "foodcore", "api", "SalonApiController.java"),
                Path.of("src", "main", "java", "com", "foodcore", "service", "impl", "PlanillaServiceImpl.java"),
                Path.of("src", "main", "java", "com", "foodcore", "controller", "PlanillaController.java"),
                Path.of("src", "main", "java", "com", "foodcore", "controller", "reportes",
                        "DefaultReportesAvanzadosPresenter.java"),
                Path.of("src", "main", "java", "com", "foodcore", "controller", "AnalisisMermasController.java"),
                Path.of("src", "main", "java", "com", "foodcore", "controller", "ReportesAvanzadosController.java"),
                Path.of("src", "main", "java", "com", "foodcore", "controller", "ReportesController.java")
        );
        for (Path p : objetivos) {
            String content = Files.readString(p, StandardCharsets.UTF_8);
            assertTrue(!content.contains(".doubleValue()"),
                    "No debe permanecer .doubleValue() directo en " + p);
        }
    }
}
