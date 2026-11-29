package com.foodcore.dao.impl;

import com.foodcore.dao.ExportacionContableDAO;
import com.foodcore.model.dto.TurnoZResumenDTO;
import com.foodcore.model.dto.VentaSunatRowDTO;
import com.foodcore.util.ExcelMoneyCellWriter;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Implementación JDBC para consultas contables de exportación SUNAT y cierres Z (PR-15).
 */
public class ExportacionContableDAOImpl implements ExportacionContableDAO {

    private static final DateTimeFormatter PERIODO_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    @Override
    public List<VentaSunatRowDTO> listarVentasParaSunat(Connection conn, LocalDate inicio, LocalDate fin)
            throws SQLException {
        List<VentaSunatRowDTO> lista = new ArrayList<>();
        String sql = "SELECT v.id_venta, v.fecha_hora, v.subtotal, v.igv, v.total, v.metodo_pago, v.estado, "
                + "cp.tipo_comprobante, cp.serie AS comp_serie, cp.numero AS comp_numero, "
                + "cli.tipo_documento AS cli_tipo_doc, cli.numero_documento AS cli_num_doc, "
                + "COALESCE(NULLIF(cli.razon_social, ''), NULLIF(cli.nombre_razon_social, ''), "
                + "         NULLIF(p.cliente_nombre, ''), 'CLIENTE VARIOS') AS nombre_cliente_final "
                + "FROM venta v "
                + "LEFT JOIN pedido p ON v.id_pedido = p.id_pedido "
                + "LEFT JOIN cliente cli ON COALESCE(v.id_cliente, p.id_cliente) = cli.id_cliente "
                + "LEFT JOIN comprobante_pago cp ON cp.id_comprobante = ("
                + "  SELECT MAX(cp2.id_comprobante) FROM comprobante_pago cp2 WHERE cp2.id_venta = v.id_venta"
                + ") "
                + "WHERE v.fecha_hora >= ? AND v.fecha_hora < ? "
                + "ORDER BY v.fecha_hora ASC, v.id_venta ASC";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(inicio.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(fin.plusDays(1).atStartOfDay()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int idVenta = rs.getInt("id_venta");
                    LocalDate f = rs.getTimestamp("fecha_hora").toLocalDateTime().toLocalDate();
                    String periodo = f.format(PERIODO_FMT);
                    String fechaStr = f.toString();

                    String tipoCompRaw = rs.getString("tipo_comprobante");
                    String tipoComprobante = mapearTipoComprobante(tipoCompRaw);

                    String serieRaw = rs.getString("comp_serie");
                    String serie = (serieRaw != null && !serieRaw.isBlank()) ? serieRaw.trim() : "B001";
                    String numRaw = rs.getString("comp_numero");
                    String numero = (numRaw != null && !numRaw.isBlank())
                            ? numRaw.trim() : String.format(Locale.US, "%08d", idVenta);

                    String tipoDocRaw = rs.getString("cli_tipo_doc");
                    String numDocRaw = rs.getString("cli_num_doc");
                    String tipoDocCliente = resolverTipoDocCliente(tipoDocRaw, numDocRaw);
                    String docCliente = (numDocRaw != null && !numDocRaw.isBlank()) ? numDocRaw.trim() : "00000000";

                    lista.add(new VentaSunatRowDTO(
                            idVenta,
                            periodo,
                            fechaStr,
                            fechaStr,
                            tipoComprobante,
                            serie,
                            numero,
                            tipoDocCliente,
                            docCliente,
                            rs.getString("nombre_cliente_final"),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("subtotal")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("igv")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("total")),
                            rs.getString("metodo_pago"),
                            "COMPLETADA".equalsIgnoreCase(rs.getString("estado")) ? "1" : "2"
                    ));
                }
            }
        }
        return lista;
    }

    @Override
    public List<TurnoZResumenDTO> listarTurnosZCaja(Connection conn, LocalDate inicio, LocalDate fin)
            throws SQLException {
        List<TurnoZResumenDTO> turnos = new ArrayList<>();
        String sql = "SELECT c.*, "
                + "COALESCE((SELECT SUM(CASE "
                + "  WHEN m.tipo_movimiento = 'VENTA' THEN m.monto "
                + "  WHEN m.tipo_movimiento IN ('ANULACION', 'DEVOLUCION') THEN -ABS(m.monto) "
                + "  ELSE 0.00 END) FROM movimiento_caja m "
                + "  WHERE m.id_caja = c.id_caja AND COALESCE(m.medio_pago, 'EFECTIVO') = 'EFECTIVO'), 0.00) AS total_ventas_efectivo, "
                + "COALESCE((SELECT SUM(CASE "
                + "  WHEN m.tipo_movimiento = 'VENTA' THEN m.monto "
                + "  WHEN m.tipo_movimiento IN ('ANULACION', 'DEVOLUCION') THEN -ABS(m.monto) "
                + "  ELSE 0.00 END) FROM movimiento_caja m "
                + "  WHERE m.id_caja = c.id_caja AND m.medio_pago = 'TARJETA'), 0.00) AS total_ventas_tarjeta, "
                + "COALESCE((SELECT SUM(CASE "
                + "  WHEN m.tipo_movimiento = 'VENTA' THEN m.monto "
                + "  WHEN m.tipo_movimiento IN ('ANULACION', 'DEVOLUCION') THEN -ABS(m.monto) "
                + "  ELSE 0.00 END) FROM movimiento_caja m "
                + "  WHERE m.id_caja = c.id_caja AND m.medio_pago NOT IN ('EFECTIVO', 'TARJETA')), 0.00) AS total_otros_medios, "
                + "COALESCE((SELECT SUM(ABS(m.monto)) FROM movimiento_caja m "
                + "  WHERE m.id_caja = c.id_caja "
                + "    AND m.tipo_movimiento IN ('EGRESO', 'ANULACION', 'DEVOLUCION') "
                + "    AND m.tipo_movimiento <> 'CIERRE_Z' "
                + "    AND COALESCE(m.concepto, '') NOT LIKE 'Cierre Z de turno%'), 0.00) AS total_egresos "
                + "FROM caja c "
                + "WHERE c.fecha_apertura >= ? AND c.fecha_apertura < ? "
                + "ORDER BY c.fecha_apertura DESC";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(inicio.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(fin.plusDays(1).atStartOfDay()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp("fecha_apertura");
                    LocalDateTime fechaApertura = ts != null ? ts.toLocalDateTime() : null;
                    turnos.add(new TurnoZResumenDTO(
                            rs.getInt("id_caja"),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("monto_apertura")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("total_ventas_efectivo")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("total_ventas_tarjeta")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("total_otros_medios")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("total_egresos")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("monto_cierre")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("diferencia")),
                            fechaApertura
                    ));
                }
            }
        }
        return turnos;
    }

    @Override
    public List<VentaSunatRowDTO> listarVentasResumenPeriodo(Connection conn, LocalDate ini, LocalDate fin)
            throws SQLException {
        List<VentaSunatRowDTO> ventas = new ArrayList<>();
        String sqlVentas = "SELECT v.*, p.cliente_nombre "
                + "FROM venta v "
                + "LEFT JOIN pedido p ON v.id_pedido = p.id_pedido "
                + "WHERE DATE(v.fecha_hora) BETWEEN ? AND ? "
                + "ORDER BY v.fecha_hora DESC";

        try (PreparedStatement ps = conn.prepareStatement(sqlVentas)) {
            ps.setDate(1, Date.valueOf(ini));
            ps.setDate(2, Date.valueOf(fin));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String fechaEmision = rs.getTimestamp("fecha_hora").toLocalDateTime().toLocalDate().toString();
                    String cli = rs.getString("cliente_nombre");
                    String nombreCliente = (cli != null && !cli.isBlank()) ? cli : "CLIENTES VARIOS";
                    ventas.add(new VentaSunatRowDTO(
                            rs.getInt("id_venta"),
                            null,
                            fechaEmision,
                            null,
                            null,
                            "B001",
                            null,
                            null,
                            null,
                            nombreCliente,
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("subtotal")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("igv")),
                            ExcelMoneyCellWriter.normalizarMoneda(rs.getBigDecimal("total")),
                            rs.getString("metodo_pago"),
                            "COMPLETADA".equalsIgnoreCase(rs.getString("estado")) ? "1" : "2"
                    ));
                }
            }
        }
        return ventas;
    }

    private static String mapearTipoComprobante(String tipoCompRaw) {
        if ("FACTURA".equalsIgnoreCase(tipoCompRaw)) {
            return "01";
        }
        if ("BOLETA".equalsIgnoreCase(tipoCompRaw)) {
            return "03";
        }
        if ("TICKET".equalsIgnoreCase(tipoCompRaw)) {
            return "12";
        }
        return "03";
    }

    private static String resolverTipoDocCliente(String tipoDocRaw, String numDocRaw) {
        if ("RUC".equalsIgnoreCase(tipoDocRaw) || (numDocRaw != null && numDocRaw.trim().length() == 11)) {
            return "6";
        }
        if ("DNI".equalsIgnoreCase(tipoDocRaw) || (numDocRaw != null && numDocRaw.trim().length() == 8)) {
            return "1";
        }
        return "0";
    }
}
