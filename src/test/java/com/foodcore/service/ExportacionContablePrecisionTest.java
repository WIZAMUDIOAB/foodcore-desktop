package com.foodcore.service;

import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.CompraDAO;
import com.foodcore.dao.ExportacionContableDAO;
import com.foodcore.dao.VentaDAO;
import com.foodcore.model.Compra;
import com.foodcore.model.dto.TurnoZResumenDTO;
import com.foodcore.model.dto.VentaSunatRowDTO;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de precisión {@code BigDecimal}, sanitización de fórmulas Excel y
 * extracción SQL hacia {@link ExportacionContableDAO} en {@link ExportacionContableService}.
 */
class ExportacionContablePrecisionTest {

    @Test
    @DisplayName("PLE 14.1 exporta 0.10 + 0.20 = 0.30, 19.99, 12345.67, excluye anuladas y sanitiza fórmulas")
    void pleVentas14_1PreservaPrecisionYExcluyeAnuladas(@TempDir Path tempDir) throws Exception {
        LocalDate hoy = LocalDate.of(2026, 11, 26);
        List<VentaSunatRowDTO> rows = List.of(
                new VentaSunatRowDTO(1, "202611", "2026-11-26", "2026-11-26", "03", "B001", "00000001",
                        "1", "12345678", "=CMD|' /C calc'!A0",
                        new BigDecimal("0.08"), new BigDecimal("0.02"), new BigDecimal("0.10"), "EFECTIVO", "1"),
                new VentaSunatRowDTO(2, "202611", "2026-11-26", "2026-11-26", "01", "F001", "00000002",
                        "6", "20123456789", "Cliente B",
                        new BigDecimal("0.17"), new BigDecimal("0.03"), new BigDecimal("0.20"), "TARJETA", "1"),
                new VentaSunatRowDTO(3, "202611", "2026-11-26", "2026-11-26", "03", "B001", "00000003",
                        "1", "87654321", "Cliente C",
                        new BigDecimal("16.94"), new BigDecimal("3.05"), new BigDecimal("19.99"), "YAPE", "1"),
                new VentaSunatRowDTO(4, "202611", "2026-11-26", "2026-11-26", "01", "F001", "00000004",
                        "6", "20999999999", "Empresa Grande",
                        new BigDecimal("10462.43"), new BigDecimal("1883.24"), new BigDecimal("12345.67"),
                        "TRANSFERENCIA", "1"),
                new VentaSunatRowDTO(5, "202611", "2026-11-26", "2026-11-26", "03", "B001", "00000005",
                        "1", "11111111", "Anulada No Suma",
                        new BigDecimal("100.00"), new BigDecimal("18.00"), new BigDecimal("118.00"), "EFECTIVO", "2")
        );

        ExportacionContableService service = crearServicioConStubs(rows, List.of(), List.of());
        File excel = tempDir.resolve("ple_14_1.xlsx").toFile();
        service.exportarVentasSunat14_1_Excel(hoy, hoy, excel);
        assertTrue(excel.exists() && excel.length() > 1000);

        try (FileInputStream fis = new FileInputStream(excel);
             Workbook wb = new XSSFWorkbook(fis)) {
            Sheet sheet = wb.getSheet("PLE_SUNAT_14.1_VENTAS");
            assertEquals("'=CMD|' /C calc'!A0", sheet.getRow(4).getCell(9).getStringCellValue());
            assertEquals(0.10, sheet.getRow(4).getCell(12).getNumericCellValue(), 1e-9);
            assertEquals(19.99, sheet.getRow(6).getCell(12).getNumericCellValue(), 1e-9);
            assertEquals(12345.67, sheet.getRow(7).getCell(12).getNumericCellValue(), 1e-9);
            assertEquals(0.00, sheet.getRow(8).getCell(12).getNumericCellValue(), 1e-9);

            Row totRow = sheet.getRow(9);
            assertEquals(10479.62, totRow.getCell(10).getNumericCellValue(), 1e-9);
            assertEquals(1886.34, totRow.getCell(11).getNumericCellValue(), 1e-9);
            assertEquals(12365.96, totRow.getCell(12).getNumericCellValue(), 1e-9);
        }
    }

    @Test
    @DisplayName("PLE 8.1, Resumen Caja Z PDF y consultarResumenPeriodoContable operan sin SQL en servicio")
    void comprasPdfYResumenPeriodoOperanViaDao(@TempDir Path tempDir) throws Exception {
        LocalDate hoy = LocalDate.of(2026, 11, 26);

        Compra c1 = new Compra();
        c1.setIdCompra(1);
        c1.setFechaEmision(hoy);
        c1.setSerie("F001");
        c1.setNumero("100");
        c1.setRucProveedor("20111222333");
        c1.setRazonSocialProveedor("Proveedor Uno");
        c1.setBaseImponible(new BigDecimal("10.00"));
        c1.setIgv(new BigDecimal("1.80"));
        c1.setTotal(new BigDecimal("11.80"));
        c1.setEstado("REGISTRADA");

        Compra cAnulada = new Compra();
        cAnulada.setIdCompra(2);
        cAnulada.setFechaEmision(hoy);
        cAnulada.setBaseImponible(new BigDecimal("99.00"));
        cAnulada.setIgv(new BigDecimal("17.82"));
        cAnulada.setTotal(new BigDecimal("116.82"));
        cAnulada.setEstado("ANULADA");

        List<VentaSunatRowDTO> resumenRows = List.of(
                new VentaSunatRowDTO(10, null, "2026-11-26", null, null, "B001", null,
                        null, null, "Cliente", new BigDecimal("0.08"), new BigDecimal("0.02"),
                        new BigDecimal("0.10"), "EFECTIVO", "1"),
                new VentaSunatRowDTO(11, null, "2026-11-26", null, null, "B001", null,
                        null, null, "Cliente", new BigDecimal("0.17"), new BigDecimal("0.03"),
                        new BigDecimal("0.20"), "EFECTIVO", "1")
        );
        List<TurnoZResumenDTO> turnos = List.of(
                new TurnoZResumenDTO(1, new BigDecimal("100.00"), new BigDecimal("50.00"),
                        new BigDecimal("25.00"), new BigDecimal("10.00"), new BigDecimal("5.00"),
                        new BigDecimal("180.00"), new BigDecimal("0.00"),
                        LocalDateTime.of(2026, 11, 26, 8, 0))
        );

        ExportacionContableService service = crearServicioConStubs(resumenRows, turnos, List.of(c1, cAnulada));

        File comprasXlsx = tempDir.resolve("ple_8_1.xlsx").toFile();
        service.exportarComprasSunat8_1_Excel(hoy, hoy, comprasXlsx);
        try (FileInputStream fis = new FileInputStream(comprasXlsx);
             Workbook wb = new XSSFWorkbook(fis)) {
            Sheet sheet = wb.getSheet("PLE_SUNAT_8.1_COMPRAS");
            assertEquals(11.80, sheet.getRow(6).getCell(11).getNumericCellValue(), 1e-9);
        }

        File pdf = tempDir.resolve("caja_z.pdf").toFile();
        service.exportarResumenCajaMensualPdf(hoy, hoy, pdf);
        assertTrue(pdf.exists() && pdf.length() > 500);

        ExportacionContableService.PeriodoContableResumen periodo =
                service.consultarResumenPeriodoContable(hoy, hoy);
        assertEquals(2, periodo.ventas().size());
        assertEquals(0, new BigDecimal("0.30").compareTo(periodo.sumTotal()));
        assertEquals(0, new BigDecimal("128.62").compareTo(periodo.sumCompras()));
    }

    @Test
    @DisplayName("ExportacionContableService no contiene PreparedStatement ni .doubleValue()")
    void servicioSinSqlNiDoubleValue() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/foodcore/service/ExportacionContableService.java"));
        assertFalse(source.contains("PreparedStatement"),
                "ExportacionContableService debe delegar JDBC en ExportacionContableDAO");
        assertFalse(source.contains(".doubleValue()"),
                "ExportacionContableService debe usar ExcelMoneyCellWriter.writeMoney");
    }

    private static ExportacionContableService crearServicioConStubs(
            List<VentaSunatRowDTO> ventas,
            List<TurnoZResumenDTO> turnos,
            List<Compra> compras) {
        Connection connProxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> "close".equals(method.getName()) ? null : false);
        VentaDAO ventaDAO = (VentaDAO) Proxy.newProxyInstance(
                VentaDAO.class.getClassLoader(),
                new Class<?>[]{VentaDAO.class},
                (p, m, a) -> null);
        CajaDAO cajaDAO = (CajaDAO) Proxy.newProxyInstance(
                CajaDAO.class.getClassLoader(),
                new Class<?>[]{CajaDAO.class},
                (p, m, a) -> null);
        CompraDAO compraDAO = (CompraDAO) Proxy.newProxyInstance(
                CompraDAO.class.getClassLoader(),
                new Class<?>[]{CompraDAO.class},
                (p, m, a) -> "listarPorRangoFecha".equals(m.getName()) ? compras : null);
        ExportacionContableDAO dao = new ExportacionContableDAO() {
            @Override
            public List<VentaSunatRowDTO> listarVentasParaSunat(Connection conn, LocalDate inicio, LocalDate fin) {
                return ventas;
            }

            @Override
            public List<TurnoZResumenDTO> listarTurnosZCaja(Connection conn, LocalDate inicio, LocalDate fin)
                    throws SQLException {
                return turnos;
            }

            @Override
            public List<VentaSunatRowDTO> listarVentasResumenPeriodo(
                    Connection conn, LocalDate inicio, LocalDate fin) {
                return ventas;
            }
        };
        return new ExportacionContableService(ventaDAO, compraDAO, cajaDAO, dao, () -> connProxy);
    }
}
