package com.foodcore.service;

import com.foodcore.model.Asistencia;
import com.foodcore.util.ExcelMoneyCellWriter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias de precisión decimal con {@link BigDecimal} para {@link Asistencia}
 * y {@link ExcelMoneyCellWriter} (F-FIN-007..011).
 */
class AsistenciaPrecisionBigDecimalTest {

    @Test
    @DisplayName("Asistencia normaliza nulos a 0.00 y redondea a escala 2 HALF_UP sin double")
    void asistenciaNormalizaEscalaYNulosExactos() {
        Asistencia asistencia = new Asistencia();
        assertEquals(new BigDecimal("0.00"), asistencia.getHorasTrabajadas());
        assertEquals(new BigDecimal("0.00"), asistencia.getHorasExtra());

        asistencia.setHorasTrabajadas(null);
        asistencia.setHorasExtra(null);
        assertEquals(new BigDecimal("0.00"), asistencia.getHorasTrabajadas());
        assertEquals(new BigDecimal("0.00"), asistencia.getHorasExtra());

        BigDecimal sumaExacta = new BigDecimal("0.10").add(new BigDecimal("0.20"));
        asistencia.setHorasTrabajadas(sumaExacta);
        assertEquals(new BigDecimal("0.30"), asistencia.getHorasTrabajadas());

        asistencia.setHorasTrabajadas(new BigDecimal("19.995"));
        asistencia.setHorasExtra(new BigDecimal("19.99"));
        assertEquals(new BigDecimal("20.00"), asistencia.getHorasTrabajadas());
        assertEquals(new BigDecimal("19.99"), asistencia.getHorasExtra());
    }

    @Test
    @DisplayName("ExcelMoneyCellWriter escribe valores exactos escala 2 HALF_UP en POI y rechaza celda nula")
    void excelMoneyCellWriterPreservaPrecisionYRedondeo() throws Exception {
        assertThrows(NullPointerException.class, () -> ExcelMoneyCellWriter.writeMoney(null, BigDecimal.TEN));
        assertEquals(new BigDecimal("0.00"), ExcelMoneyCellWriter.normalizarMoneda(null));
        assertEquals(new BigDecimal("20.00"), ExcelMoneyCellWriter.normalizarMoneda(new BigDecimal("19.995")));
        assertEquals(new BigDecimal("12345.67"), ExcelMoneyCellWriter.normalizarMoneda(new BigDecimal("12345.67")));

        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Test");
            Row row = sheet.createRow(0);
            Cell c1 = row.createCell(0);
            Cell c2 = row.createCell(1);
            Cell c3 = row.createCell(2);
            Cell c4 = row.createCell(3);

            ExcelMoneyCellWriter.writeMoney(c1, new BigDecimal("0.10").add(new BigDecimal("0.20")));
            ExcelMoneyCellWriter.writeMoney(c2, new BigDecimal("19.995"));
            ExcelMoneyCellWriter.writeMoney(c3, new BigDecimal("12345.67"));
            ExcelMoneyCellWriter.writeMoney(c4, null);

            assertEquals(new BigDecimal("0.30"),
                    BigDecimal.valueOf(c1.getNumericCellValue()).setScale(2, RoundingMode.HALF_UP));
            assertEquals(new BigDecimal("20.00"),
                    BigDecimal.valueOf(c2.getNumericCellValue()).setScale(2, RoundingMode.HALF_UP));
            assertEquals(new BigDecimal("12345.67"),
                    BigDecimal.valueOf(c3.getNumericCellValue()).setScale(2, RoundingMode.HALF_UP));
            assertEquals(new BigDecimal("0.00"),
                    BigDecimal.valueOf(c4.getNumericCellValue()).setScale(2, RoundingMode.HALF_UP));
            assertNotNull(wb);
        }
    }

    @Test
    @DisplayName("AsistenciaService calcula horas trabajadas y extra con división exacta HALF_UP")
    void asistenciaServiceCalculaMinutosYHorasExtraExactas() {
        LocalDateTime t0 = LocalDateTime.of(2026, 5, 10, 8, 0);

        BigDecimal[] jornada10Min = AsistenciaService.calcularHorasJornada(t0, t0.plusMinutes(10));
        assertEquals(new BigDecimal("0.17"), jornada10Min[0]);
        assertEquals(new BigDecimal("0.00"), jornada10Min[1]);

        BigDecimal[] jornada95Horas = AsistenciaService.calcularHorasJornada(t0, t0.plusMinutes(570));
        assertEquals(new BigDecimal("9.50"), jornada95Horas[0]);
        assertEquals(new BigDecimal("1.50"), jornada95Horas[1]);

        BigDecimal[] jornadaNula = AsistenciaService.calcularHorasJornada(null, t0);
        assertEquals(new BigDecimal("0.00"), jornadaNula[0]);
        assertEquals(new BigDecimal("0.00"), jornadaNula[1]);
    }
}
