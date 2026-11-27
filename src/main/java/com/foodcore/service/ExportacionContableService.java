package com.foodcore.service;

import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.CompraDAO;
import com.foodcore.dao.ExportacionContableDAO;
import com.foodcore.dao.VentaDAO;
import com.foodcore.dao.impl.CajaDAOImpl;
import com.foodcore.dao.impl.CompraDAOImpl;
import com.foodcore.dao.impl.ExportacionContableDAOImpl;
import com.foodcore.dao.impl.VentaDAOImpl;
import com.foodcore.model.Compra;
import com.foodcore.model.dto.TurnoZResumenDTO;
import com.foodcore.model.dto.VentaSunatRowDTO;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.ExcelMoneyCellWriter;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.awt.Color;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ExportacionContableService {

    private static final Logger LOGGER = Logger.getLogger(ExportacionContableService.class.getName());

    private final VentaDAO ventaDAO;
    private final CompraDAO compraDAO;
    private final CajaDAO cajaDAO;
    private final ExportacionContableDAO exportacionContableDAO;
    private final JdbcTransactionManager.ConnectionSupplier connectionSupplier;

    public ExportacionContableService() {
        this(new VentaDAOImpl(), new CompraDAOImpl(), new CajaDAOImpl(),
                new ExportacionContableDAOImpl(), ConexionBD::getConnection);
    }

    public ExportacionContableService(VentaDAO ventaDAO, CompraDAO compraDAO, CajaDAO cajaDAO) {
        this(ventaDAO, compraDAO, cajaDAO, new ExportacionContableDAOImpl(), ConexionBD::getConnection);
    }

    public ExportacionContableService(VentaDAO ventaDAO,
                                      CompraDAO compraDAO,
                                      CajaDAO cajaDAO,
                                      ExportacionContableDAO exportacionContableDAO) {
        this(ventaDAO, compraDAO, cajaDAO, exportacionContableDAO, ConexionBD::getConnection);
    }

    ExportacionContableService(VentaDAO ventaDAO,
                               CompraDAO compraDAO,
                               CajaDAO cajaDAO,
                               ExportacionContableDAO exportacionContableDAO,
                               JdbcTransactionManager.ConnectionSupplier connectionSupplier) {
        this.ventaDAO = ventaDAO;
        this.compraDAO = Objects.requireNonNull(compraDAO, "compraDAO requerido");
        this.cajaDAO = cajaDAO;
        this.exportacionContableDAO = Objects.requireNonNull(exportacionContableDAO, "exportacionContableDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "connectionSupplier requerido");
    }

    public void exportarVentasSunat14_1_Excel(LocalDate inicio, LocalDate fin, File archivoDestino) throws Exception {
        List<VentaRegistroSunat> registros = obtenerVentasParaSunat(inicio, fin);

        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("PLE_SUNAT_14.1_VENTAS");

            // Estilo Header
            CellStyle headerStyle = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setBorderBottom(BorderStyle.THIN);

            // Título
            Row titleRow = sheet.createRow(0);
            Cell titleCell = titleRow.createCell(0);
            titleCell.setCellValue("FORMATO 14.1: REGISTRO DE VENTAS E INGRESOS (PLE SUNAT) - FOODCORE ERP");

            Row periodRow = sheet.createRow(1);
            periodRow.createCell(0).setCellValue("Período: " + inicio + " al " + fin + " | RUC Empresa: 20601234567 | Razón Social: FOODCORE S.A.C.");

            String[] headers = {
                    "Periodo", "Correlativo", "Fecha Emisión", "Fecha Venc.", "Tipo Comp.", "Serie",
                    "Número", "Tipo Doc Cliente", "RUC/DNI Cliente", "Razón Social / Nombre",
                    "Base Imponible", "IGV (18%)", "Importe Total", "Medio Pago", "Estado"
            };

            Row headerRow = sheet.createRow(3);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIdx = 4;
            BigDecimal totalBase = BigDecimal.ZERO;
            BigDecimal totalIgv = BigDecimal.ZERO;
            BigDecimal totalVenta = BigDecimal.ZERO;

            for (VentaRegistroSunat r : registros) {
                boolean anulada = !"1".equals(r.estado);
                BigDecimal subFila = anulada ? BigDecimal.ZERO : normalizarMoneda(r.subtotal);
                BigDecimal igvFila = anulada ? BigDecimal.ZERO : normalizarMoneda(r.igv);
                BigDecimal totFila = anulada ? BigDecimal.ZERO : normalizarMoneda(r.total);

                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(sanitizarFormulaCelda(r.periodo));
                row.createCell(1).setCellValue(String.format(Locale.US, "M%06d", r.idVenta));
                row.createCell(2).setCellValue(sanitizarFormulaCelda(r.fechaEmision));
                row.createCell(3).setCellValue(sanitizarFormulaCelda(r.fechaVencimiento));
                row.createCell(4).setCellValue(sanitizarFormulaCelda(r.tipoComprobante));
                row.createCell(5).setCellValue(sanitizarFormulaCelda(r.serie));
                String numeroDoc = (r.numero != null && !r.numero.isBlank())
                        ? r.numero : String.format(Locale.US, "%08d", r.idVenta);
                row.createCell(6).setCellValue(sanitizarFormulaCelda(numeroDoc));
                row.createCell(7).setCellValue(sanitizarFormulaCelda(r.tipoDocCliente));
                row.createCell(8).setCellValue(sanitizarFormulaCelda(r.docCliente));
                row.createCell(9).setCellValue(sanitizarFormulaCelda(r.nombreCliente));
                ExcelMoneyCellWriter.writeMoney(row.createCell(10), subFila);
                ExcelMoneyCellWriter.writeMoney(row.createCell(11), igvFila);
                ExcelMoneyCellWriter.writeMoney(row.createCell(12), totFila);
                row.createCell(13).setCellValue(sanitizarFormulaCelda(r.medioPago));
                row.createCell(14).setCellValue(sanitizarFormulaCelda(r.estado));

                if (!anulada) {
                    totalBase = totalBase.add(subFila);
                    totalIgv = totalIgv.add(igvFila);
                    totalVenta = totalVenta.add(totFila);
                }
            }

            // Fila de totales (excluyendo ventas ANULADAS, acumulado en BigDecimal)
            Row totRow = sheet.createRow(rowIdx);
            totRow.createCell(9).setCellValue("TOTALES ACUMULADOS:");
            ExcelMoneyCellWriter.writeMoney(totRow.createCell(10), totalBase);
            ExcelMoneyCellWriter.writeMoney(totRow.createCell(11), totalIgv);
            ExcelMoneyCellWriter.writeMoney(totRow.createCell(12), totalVenta);

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            try (FileOutputStream fos = new FileOutputStream(archivoDestino)) {
                workbook.write(fos);
            }
        }
    }

    public void exportarComprasSunat8_1_Excel(LocalDate inicio, LocalDate fin, File archivoDestino) throws Exception {
        List<Compra> compras;
        try (Connection conn = connectionSupplier.getConnection()) {
            compras = compraDAO.listarPorRangoFecha(conn, inicio, fin);
        }

        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("PLE_SUNAT_8.1_COMPRAS");

            CellStyle headerStyle = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_GREEN.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row titleRow = sheet.createRow(0);
            titleRow.createCell(0).setCellValue("FORMATO 8.1: REGISTRO DE COMPRAS (PLE SUNAT) - FOODCORE ERP");

            Row periodRow = sheet.createRow(1);
            periodRow.createCell(0).setCellValue("Período: " + inicio + " al " + fin + " | RUC: 20601234567 | FOODCORE S.A.C.");

            String[] headers = {
                    "Periodo", "Correlativo", "Fecha Emisión", "Tipo Comp.", "Serie", "Número",
                    "Tipo Doc Proveedor", "RUC Proveedor", "Razón Social Proveedor",
                    "Base Imponible", "IGV (18%)", "Importe Total", "Estado"
            };

            Row headerRow = sheet.createRow(3);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIdx = 4;
            BigDecimal totBase = BigDecimal.ZERO;
            BigDecimal totIgv = BigDecimal.ZERO;
            BigDecimal totCompra = BigDecimal.ZERO;

            for (Compra c : compras) {
                boolean anulada = "ANULADA".equalsIgnoreCase(c.getEstado());
                BigDecimal baseBd = anulada ? BigDecimal.ZERO : normalizarMoneda(c.getBaseImponible());
                BigDecimal igvBd = anulada ? BigDecimal.ZERO : normalizarMoneda(c.getIgv());
                BigDecimal totBd = anulada ? BigDecimal.ZERO : normalizarMoneda(c.getTotal());

                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(c.getFechaEmision() != null ? c.getFechaEmision().format(DateTimeFormatter.ofPattern("yyyyMM")) : "");
                row.createCell(1).setCellValue(String.format(Locale.US, "C%06d", c.getIdCompra()));
                row.createCell(2).setCellValue(c.getFechaEmision() != null ? c.getFechaEmision().toString() : "");
                row.createCell(3).setCellValue("01"); // Factura
                row.createCell(4).setCellValue(sanitizarFormulaCelda(c.getSerie()));
                row.createCell(5).setCellValue(sanitizarFormulaCelda(c.getNumero()));
                row.createCell(6).setCellValue("6"); // RUC
                row.createCell(7).setCellValue(sanitizarFormulaCelda(c.getRucProveedor()));
                row.createCell(8).setCellValue(sanitizarFormulaCelda(c.getRazonSocialProveedor()));
                ExcelMoneyCellWriter.writeMoney(row.createCell(9), baseBd);
                ExcelMoneyCellWriter.writeMoney(row.createCell(10), igvBd);
                ExcelMoneyCellWriter.writeMoney(row.createCell(11), totBd);
                row.createCell(12).setCellValue(sanitizarFormulaCelda(c.getEstado()));

                if (!anulada) {
                    totBase = totBase.add(baseBd);
                    totIgv = totIgv.add(igvBd);
                    totCompra = totCompra.add(totBd);
                }
            }

            Row totRow = sheet.createRow(rowIdx);
            totRow.createCell(8).setCellValue("TOTAL COMPRAS:");
            ExcelMoneyCellWriter.writeMoney(totRow.createCell(9), totBase);
            ExcelMoneyCellWriter.writeMoney(totRow.createCell(10), totIgv);
            ExcelMoneyCellWriter.writeMoney(totRow.createCell(11), totCompra);

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            try (FileOutputStream fos = new FileOutputStream(archivoDestino)) {
                workbook.write(fos);
            }
        }
    }

    public void exportarResumenCajaMensualPdf(LocalDate inicio, LocalDate fin, File archivoDestino) throws Exception {
        List<TurnoZResumen> turnos = new ArrayList<>();
        try (Connection conn = connectionSupplier.getConnection()) {
            for (TurnoZResumenDTO dto : exportacionContableDAO.listarTurnosZCaja(conn, inicio, fin)) {
                turnos.add(mapearTurnoZ(dto));
            }
        }

        try (FileOutputStream fos = new FileOutputStream(archivoDestino)) {
            Document document = new Document();
            PdfWriter.getInstance(document, fos);
            try {
                document.open();

                Font fontTitulo = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, Color.BLACK);
                Font fontSub = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.DARK_GRAY);
                Font fontH = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
                Font fontB = FontFactory.getFont(FontFactory.HELVETICA, 8, Color.BLACK);

                Paragraph pTit = new Paragraph("FOODCORE ERP — RESUMEN MENSUAL DE CIERRES Z DE CAJA", fontTitulo);
                pTit.setAlignment(Element.ALIGN_CENTER);
                document.add(pTit);

                Paragraph pP = new Paragraph("Rango evaluado: " + inicio + " al " + fin + " | Generado automáticamente", fontSub);
                pP.setAlignment(Element.ALIGN_CENTER);
                pP.setSpacingAfter(15);
                document.add(pP);

                PdfPTable table = new PdfPTable(8);
                table.setWidthPercentage(100);
                table.setWidths(new float[]{1.2f, 1.8f, 1.2f, 1.4f, 1.4f, 1.2f, 1.2f, 1.2f});

                String[] headers = {"Turno #", "Apertura", "Saldo Inic.", "Ventas Efec.", "Ventas Digit.", "Egresos", "Saldo Real", "Diferencia"};
                for (String h : headers) {
                    PdfPCell c = new PdfPCell(new Phrase(h, fontH));
                    c.setBackgroundColor(new Color(25, 42, 86));
                    c.setPadding(5);
                    c.setHorizontalAlignment(Element.ALIGN_CENTER);
                    table.addCell(c);
                }

                BigDecimal sumEfec = BigDecimal.ZERO;
                BigDecimal sumDigit = BigDecimal.ZERO;
                BigDecimal sumEgr = BigDecimal.ZERO;
                BigDecimal sumDif = BigDecimal.ZERO;

                for (TurnoZResumen t : turnos) {
                    table.addCell(new Phrase("#" + t.idTurno, fontB));
                    table.addCell(new Phrase(t.fechaApertura != null ? t.fechaApertura.format(DateTimeFormatter.ofPattern("dd/MM HH:mm")) : "-", fontB));
                    table.addCell(new Phrase(String.format(Locale.US, "S/ %.2f", t.saldoInicialBd), fontB));
                    table.addCell(new Phrase(String.format(Locale.US, "S/ %.2f", t.totalVentasEfectivoBd), fontB));
                    BigDecimal ventasDig = t.totalVentasTarjetaBd.add(t.totalOtrosMediosBd);
                    table.addCell(new Phrase(String.format(Locale.US, "S/ %.2f", ventasDig), fontB));
                    table.addCell(new Phrase(String.format(Locale.US, "S/ %.2f", t.totalEgresosBd), fontB));
                    table.addCell(new Phrase(String.format(Locale.US, "S/ %.2f", t.saldoRealBd), fontB));
                    table.addCell(new Phrase(String.format(Locale.US, "S/ %.2f", t.diferenciaBd), fontB));

                    sumEfec = sumEfec.add(t.totalVentasEfectivoBd);
                    sumDigit = sumDigit.add(ventasDig);
                    sumEgr = sumEgr.add(t.totalEgresosBd);
                    sumDif = sumDif.add(t.diferenciaBd);
                }

                document.add(table);

                Paragraph pTot = new Paragraph(String.format(Locale.US, "%nTOTALES CONSOLIDADOS DEL MES:%n"
                        + "Total Efectivo Recaudado: S/ %.2f | Total Canales Digitales: S/ %.2f%n"
                        + "Total Egresos de Caja: S/ %.2f | Diferencia Neta de Arqueos: S/ %.2f",
                        sumEfec, sumDigit, sumEgr, sumDif), fontTitulo);
                pTot.setSpacingBefore(15);
                document.add(pTot);
            } finally {
                if (document.isOpen()) {
                    document.close();
                }
            }
        }
    }

    public void exportarReporteGenericoCsv(List<String> encabezados, List<List<String>> filas, File archivoDestino) throws Exception {
        try (BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(archivoDestino), StandardCharsets.UTF_8))) {
            // Escribir BOM para que Microsoft Excel lo abra correctamente en UTF-8
            bw.write("\ufeff");
            bw.write(String.join(",", sanitizarCamposCsv(encabezados)));
            bw.newLine();

            for (List<String> fila : filas) {
                bw.write(String.join(",", sanitizarCamposCsv(fila)));
                bw.newLine();
            }
        }
    }

    public void exportarReporteGenericoExcel(String tituloHoja, List<String> encabezados, List<List<String>> filas, File archivoDestino) throws Exception {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet(tituloHoja != null ? tituloHoja : "REPORTE");

            CellStyle headerStyle = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_80_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < encabezados.size(); i++) {
                Cell c = headerRow.createCell(i);
                c.setCellValue(sanitizarFormulaCelda(encabezados.get(i)));
                c.setCellStyle(headerStyle);
            }

            int rowIdx = 1;
            for (List<String> fila : filas) {
                Row r = sheet.createRow(rowIdx++);
                for (int col = 0; col < fila.size(); col++) {
                    r.createCell(col).setCellValue(sanitizarFormulaCelda(fila.get(col)));
                }
            }

            for (int i = 0; i < encabezados.size(); i++) {
                sheet.autoSizeColumn(i);
            }

            try (FileOutputStream fos = new FileOutputStream(archivoDestino)) {
                workbook.write(fos);
            }
        }
    }

    public void exportarReporteGenericoPdf(String tituloReporte, List<String> encabezados, List<List<String>> filas, File archivoDestino) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(archivoDestino)) {
            Document document = new Document();
            PdfWriter.getInstance(document, fos);
            try {
                document.open();

                Font fontTitulo = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, Color.BLACK);
                Font fontH = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
                Font fontB = FontFactory.getFont(FontFactory.HELVETICA, 8, Color.BLACK);

                Paragraph pTit = new Paragraph("FOODCORE ERP — " + tituloReporte.toUpperCase(Locale.ROOT), fontTitulo);
                pTit.setAlignment(Element.ALIGN_CENTER);
                pTit.setSpacingAfter(10);
                document.add(pTit);

                PdfPTable table = new PdfPTable(encabezados.size());
                table.setWidthPercentage(100);

                for (String h : encabezados) {
                    PdfPCell c = new PdfPCell(new Phrase(h, fontH));
                    c.setBackgroundColor(new Color(25, 42, 86));
                    c.setPadding(4);
                    c.setHorizontalAlignment(Element.ALIGN_CENTER);
                    table.addCell(c);
                }

                for (List<String> fila : filas) {
                    for (String val : fila) {
                        table.addCell(new Phrase(val != null ? val : "", fontB));
                    }
                }

                document.add(table);
            } finally {
                if (document.isOpen()) {
                    document.close();
                }
            }
        }
    }

    /**
     * Neutraliza CSV/Excel Formula Injection prefijando apóstrofe {@code '} cuando el valor inicia con
     * {@code =}, {@code +}, {@code -}, {@code @}, {@code \t} o {@code \r}.
     */
    public static String sanitizarFormulaCelda(String valor) {
        if (valor == null || valor.isEmpty()) {
            return "";
        }
        char first = valor.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + valor;
        }
        return valor;
    }

    private static BigDecimal normalizarMoneda(BigDecimal valor) {
        return ExcelMoneyCellWriter.normalizarMoneda(valor);
    }

    private List<String> sanitizarCamposCsv(List<String> valores) {
        List<String> out = new ArrayList<>();
        for (String v : valores) {
            if (v == null) {
                out.add("\"\"");
            } else {
                String safe = sanitizarFormulaCelda(v);
                out.add("\"" + safe.replace("\"", "\"\"") + "\"");
            }
        }
        return out;
    }

    private List<VentaRegistroSunat> obtenerVentasParaSunat(LocalDate inicio, LocalDate fin) throws Exception {
        List<VentaRegistroSunat> lista = new ArrayList<>();
        try (Connection conn = connectionSupplier.getConnection()) {
            for (VentaSunatRowDTO dto : exportacionContableDAO.listarVentasParaSunat(conn, inicio, fin)) {
                lista.add(mapearVentaSunat(dto));
            }
        }
        return lista;
    }

    /**
     * Consulta el resumen contable de un período: ventas registradas y acumulados de
     * total, base imponible, IGV y compras.
     *
     * @param ini Fecha inicial del período (incluida).
     * @param fin Fecha final del período (incluida).
     * @return Resumen del período; ante error retorna ventas y acumulados en cero.
     */
    public PeriodoContableResumen consultarResumenPeriodoContable(LocalDate ini, LocalDate fin) {
        List<VentaRegistroSunat> ventas = new ArrayList<>();
        BigDecimal sumTotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal sumBase = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal sumIgv = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal sumCompras = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        try (Connection conn = connectionSupplier.getConnection()) {
            for (VentaSunatRowDTO dto : exportacionContableDAO.listarVentasResumenPeriodo(conn, ini, fin)) {
                VentaRegistroSunat r = mapearVentaSunat(dto);
                ventas.add(r);
                sumTotal = sumTotal.add(r.total).setScale(2, RoundingMode.HALF_UP);
                sumBase = sumBase.add(r.subtotal).setScale(2, RoundingMode.HALF_UP);
                sumIgv = sumIgv.add(r.igv).setScale(2, RoundingMode.HALF_UP);
            }

            List<Compra> compras = compraDAO.listarPorRangoFecha(conn, ini, fin);
            for (Compra c : compras) {
                sumCompras = sumCompras.add(normalizarMoneda(c.getTotal())).setScale(2, RoundingMode.HALF_UP);
            }
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error al cargar datos contables", ex);
        }

        return new PeriodoContableResumen(ventas, sumTotal, sumBase, sumIgv, sumCompras);
    }

    private static VentaRegistroSunat mapearVentaSunat(VentaSunatRowDTO dto) {
        VentaRegistroSunat r = new VentaRegistroSunat();
        r.idVenta = dto.idVenta();
        r.periodo = dto.periodo();
        r.fechaEmision = dto.fechaEmision();
        r.fechaVencimiento = dto.fechaVencimiento();
        r.tipoComprobante = dto.tipoComprobante();
        r.serie = dto.serie();
        r.numero = dto.numero();
        r.tipoDocCliente = dto.tipoDocCliente();
        r.docCliente = dto.docCliente();
        r.nombreCliente = dto.nombreCliente();
        r.subtotal = normalizarMoneda(dto.subtotal());
        r.igv = normalizarMoneda(dto.igv());
        r.total = normalizarMoneda(dto.total());
        r.medioPago = dto.medioPago();
        r.estado = dto.estado();
        return r;
    }

    private static TurnoZResumen mapearTurnoZ(TurnoZResumenDTO dto) {
        TurnoZResumen t = new TurnoZResumen();
        t.idTurno = dto.idTurno();
        t.saldoInicialBd = normalizarMoneda(dto.saldoInicial());
        t.totalVentasEfectivoBd = normalizarMoneda(dto.totalVentasEfectivo());
        t.totalVentasTarjetaBd = normalizarMoneda(dto.totalVentasTarjeta());
        t.totalOtrosMediosBd = normalizarMoneda(dto.totalOtrosMedios());
        t.totalEgresosBd = normalizarMoneda(dto.totalEgresos());
        t.saldoRealBd = normalizarMoneda(dto.saldoReal());
        t.diferenciaBd = normalizarMoneda(dto.diferencia());
        t.fechaApertura = dto.fechaApertura();
        return t;
    }

    /**
     * Resumen contable de un período: ventas SUNAT y acumulados de total, base, IGV y compras.
     *
     * @param ventas     Ventas del período.
     * @param sumTotal   Suma de totales de venta.
     * @param sumBase    Suma de base imponible.
     * @param sumIgv     Suma de IGV.
     * @param sumCompras Suma de totales de compra.
     */
    public record PeriodoContableResumen(
            List<VentaRegistroSunat> ventas,
            BigDecimal sumTotal,
            BigDecimal sumBase,
            BigDecimal sumIgv,
            BigDecimal sumCompras) {
        public PeriodoContableResumen {
            ventas = ventas != null ? List.copyOf(ventas) : List.of();
            sumTotal = normalizarMoneda(sumTotal);
            sumBase = normalizarMoneda(sumBase);
            sumIgv = normalizarMoneda(sumIgv);
            sumCompras = normalizarMoneda(sumCompras);
        }
    }

    public static class VentaRegistroSunat {
        public int idVenta;
        public String periodo;
        public String fechaEmision;
        public String fechaVencimiento;
        public String tipoComprobante;
        public String serie;
        public String numero;
        public String tipoDocCliente;
        public String docCliente;
        public String nombreCliente;
        public BigDecimal subtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        public BigDecimal igv = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        public BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        public String medioPago;
        public String estado;
    }

    public static class TurnoZResumen {
        public int idTurno;
        public BigDecimal saldoInicialBd;
        public BigDecimal totalVentasEfectivoBd;
        public BigDecimal totalVentasTarjetaBd;
        public BigDecimal totalOtrosMediosBd;
        public BigDecimal totalEgresosBd;
        public BigDecimal saldoRealBd;
        public BigDecimal diferenciaBd;
        public LocalDateTime fechaApertura;
    }
}
