package com.foodcore.dao.impl;

import com.foodcore.dao.ReporteDAO;

import com.foodcore.model.ResumenKpi;
import com.foodcore.model.dto.DashboardDiaKpiDTO;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.DashboardVentaRecienteDTO;
import com.foodcore.model.dto.RentabilidadProductoRawDTO;
import com.foodcore.model.dto.ReporteAvanzadoFilaRawDTO;
import com.foodcore.model.dto.VencimientoPersonalRawDTO;
import com.foodcore.model.dto.VentaMozoResumenDTO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ReporteDAOImpl implements ReporteDAO {

    private static final Logger LOGGER = Logger.getLogger(ReporteDAOImpl.class.getName());
    private static final BigDecimal CERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Override
    public Map<String, BigDecimal> obtenerVentasUltimosDias(Connection conn, int dias) throws SQLException {
        Map<String, BigDecimal> mapa = new LinkedHashMap<>();
        String sql = "SELECT DATE_FORMAT(fecha_hora, '%Y-%m-%d') AS dia, COALESCE(SUM(total), 0) AS monto " +
                     "FROM venta " +
                     "WHERE estado = 'COMPLETADA' " +
                     "  AND (? <= 0 OR fecha_hora >= DATE_SUB(NOW(), INTERVAL ? DAY)) " +
                     "GROUP BY DATE(fecha_hora), DATE_FORMAT(fecha_hora, '%Y-%m-%d') " +
                     "ORDER BY dia ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dias);
            ps.setInt(2, dias);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    mapa.put(rs.getString("dia"), rs.getBigDecimal("monto"));
                }
            }
        }
        return mapa;
    }

    @Override
    public Map<String, Integer> obtenerPlatosBajaRotacion(Connection conn, int limite) throws SQLException {
        Map<String, Integer> mapa = new LinkedHashMap<>();
        String sql = "SELECT p.nombre, COALESCE(SUM(CASE WHEN v.id_venta IS NOT NULL THEN dv.cantidad ELSE 0 END), 0) AS total_vendido " +
                     "FROM producto p " +
                     "LEFT JOIN detalle_venta dv ON p.id_producto = dv.id_producto AND COALESCE(dv.estado, 'COMPLETADO') <> 'DEVUELTO' " +
                     "LEFT JOIN venta v ON dv.id_venta = v.id_venta AND v.estado = 'COMPLETADA' " +
                     "WHERE p.activo = 1 " +
                     "GROUP BY p.id_producto, p.nombre " +
                     "ORDER BY total_vendido ASC, p.nombre ASC LIMIT ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limite);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    mapa.put(rs.getString("nombre"), rs.getInt("total_vendido"));
                }
            }
        }
        return mapa;
    }

    @Override
    public Map<String, BigDecimal> obtenerVentasPorMetodoPago(Connection conn, int dias) throws SQLException {
        Map<String, BigDecimal> mapa = new LinkedHashMap<>();
        String sql = "SELECT metodo_pago, COALESCE(SUM(total), 0) AS total_monto " +
                     "FROM venta " +
                     "WHERE estado = 'COMPLETADA' " +
                     "  AND (? <= 0 OR fecha_hora >= DATE_SUB(NOW(), INTERVAL ? DAY)) " +
                     "GROUP BY metodo_pago " +
                     "ORDER BY total_monto DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dias);
            ps.setInt(2, dias);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    mapa.put(rs.getString("metodo_pago"), rs.getBigDecimal("total_monto"));
                }
            }
        }
        return mapa;
    }

    @Override
    public ResumenKpi obtenerResumenKpi(Connection conn, int dias) throws SQLException {
        ResumenKpi kpi = new ResumenKpi();

        // 1. Total ventas, cantidad transacciones y ticket promedio
        String sqlVentas = "SELECT COALESCE(SUM(total), 0) AS total_vendido, " +
                           "       COUNT(*) AS cantidad_ventas, " +
                           "       COALESCE(AVG(total), 0) AS ticket_promedio " +
                           "FROM venta " +
                           "WHERE estado = 'COMPLETADA' " +
                           "  AND (? <= 0 OR fecha_hora >= DATE_SUB(NOW(), INTERVAL ? DAY))";
        try (PreparedStatement ps = conn.prepareStatement(sqlVentas)) {
            ps.setInt(1, dias);
            ps.setInt(2, dias);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal total = rs.getBigDecimal("total_vendido");
                    int cant = rs.getInt("cantidad_ventas");
                    BigDecimal prom = rs.getBigDecimal("ticket_promedio").setScale(2, RoundingMode.HALF_UP);
                    kpi.setTotalVentas(total != null ? total : BigDecimal.ZERO);
                    kpi.setCantidadTransacciones(cant);
                    kpi.setTicketPromedio(prom);
                }
            }
        }

        // 2. Plato estrella
        String sqlTop = "SELECT p.nombre, COALESCE(SUM(dv.cantidad), 0) AS total_qty " +
                        "FROM detalle_venta dv " +
                        "JOIN producto p ON dv.id_producto = p.id_producto " +
                        "JOIN venta v ON dv.id_venta = v.id_venta " +
                        "WHERE v.estado = 'COMPLETADA' " +
                        "  AND COALESCE(dv.estado, 'COMPLETADO') <> 'DEVUELTO' " +
                        "  AND (? <= 0 OR v.fecha_hora >= DATE_SUB(NOW(), INTERVAL ? DAY)) " +
                        "GROUP BY p.id_producto, p.nombre " +
                        "ORDER BY total_qty DESC " +
                        "LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sqlTop)) {
            ps.setInt(1, dias);
            ps.setInt(2, dias);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    kpi.setPlatoMasVendido(rs.getString("nombre"));
                    kpi.setCantidadPlatoMasVendido(rs.getInt("total_qty"));
                } else {
                    kpi.setPlatoMasVendido("Sin ventas");
                    kpi.setCantidadPlatoMasVendido(0);
                }
            }
        }

        return kpi;
    }

    @Override
    public DashboardDiaKpiDTO obtenerKpisDia(Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo)
            throws SQLException {
        BigDecimal totalVentas = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int transacciones = 0;
        BigDecimal ticketPromedio = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        String platoTop = "";
        int platoTopCant = 0;
        int mesasOcupadas = 0;
        int mesasTotales = 12;

        Timestamp inicioDia = Timestamp.valueOf(inicio);
        Timestamp finDia = Timestamp.valueOf(finExclusivo);

        String sqlKpi = "SELECT COALESCE(SUM(total), 0.00) AS suma, COUNT(*) AS tx, "
                + "COALESCE(AVG(total), 0.00) AS prom "
                + "FROM venta "
                + "WHERE estado = 'COMPLETADA' "
                + "  AND fecha_hora >= ? "
                + "  AND fecha_hora < ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlKpi)) {
            ps.setTimestamp(1, inicioDia);
            ps.setTimestamp(2, finDia);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal s = rs.getBigDecimal("suma");
                    totalVentas = s != null ? s.setScale(2, RoundingMode.HALF_UP) : totalVentas;
                    transacciones = rs.getInt("tx");
                    BigDecimal p = rs.getBigDecimal("prom");
                    if (transacciones > 0 && p != null) {
                        ticketPromedio = p.setScale(2, RoundingMode.HALF_UP);
                    }
                }
            }
        }

        String sqlTop = "SELECT p.nombre, COALESCE(SUM(dv.cantidad), 0) AS unidades "
                + "FROM detalle_venta dv "
                + "JOIN producto p ON dv.id_producto = p.id_producto "
                + "JOIN venta v ON dv.id_venta = v.id_venta "
                + "WHERE v.estado = 'COMPLETADA' "
                + "  AND v.fecha_hora >= ? "
                + "  AND v.fecha_hora < ? "
                + "GROUP BY p.id_producto, p.nombre "
                + "ORDER BY unidades DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sqlTop)) {
            ps.setTimestamp(1, inicioDia);
            ps.setTimestamp(2, finDia);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    platoTop = rs.getString("nombre");
                    platoTopCant = rs.getInt("unidades");
                }
            }
        }

        String sqlMesas = "SELECT COUNT(*) AS total, "
                + "COALESCE(SUM(CASE WHEN UPPER(estado) = 'OCUPADA' THEN 1 ELSE 0 END), 0) AS ocupadas "
                + "FROM mesa";
        try (PreparedStatement ps = conn.prepareStatement(sqlMesas);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                int totalDb = rs.getInt("total");
                if (totalDb > 0) {
                    mesasTotales = totalDb;
                }
                mesasOcupadas = rs.getInt("ocupadas");
            }
        }

        return new DashboardDiaKpiDTO(
                totalVentas, transacciones, ticketPromedio, platoTop, platoTopCant, mesasOcupadas, mesasTotales);
    }

    @Override
    public Map<String, BigDecimal> obtenerVentasPorHoraDia(
            Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo) throws SQLException {
        Map<String, BigDecimal> ventasPorHora = new TreeMap<>();
        String sqlHora = "SELECT DATE_FORMAT(fecha_hora, '%H:00') AS hora, COALESCE(SUM(total), 0.00) AS monto "
                + "FROM venta "
                + "WHERE estado = 'COMPLETADA' "
                + "  AND fecha_hora >= ? "
                + "  AND fecha_hora < ? "
                + "GROUP BY DATE_FORMAT(fecha_hora, '%H:00') "
                + "ORDER BY hora ASC";
        try (PreparedStatement ps = conn.prepareStatement(sqlHora)) {
            ps.setTimestamp(1, Timestamp.valueOf(inicio));
            ps.setTimestamp(2, Timestamp.valueOf(finExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal monto = rs.getBigDecimal("monto");
                    ventasPorHora.put(rs.getString("hora"),
                            monto != null ? monto.setScale(2, RoundingMode.HALF_UP)
                                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                }
            }
        }
        return ventasPorHora;
    }

    @Override
    public List<DashboardTopPlatoDTO> obtenerTopPlatosDia(
            Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo) throws SQLException {
        List<DashboardTopPlatoDTO> lista = new ArrayList<>();
        String sqlTop = "SELECT p.id_producto, p.nombre, COALESCE(SUM(dv.cantidad), 0) AS unidades, "
                + "COALESCE(SUM(dv.subtotal), 0.00) AS ingresos "
                + "FROM detalle_venta dv "
                + "JOIN producto p ON dv.id_producto = p.id_producto "
                + "JOIN venta v ON dv.id_venta = v.id_venta "
                + "WHERE v.estado = 'COMPLETADA' "
                + "  AND v.fecha_hora >= ? "
                + "  AND v.fecha_hora < ? "
                + "GROUP BY p.id_producto, p.nombre "
                + "ORDER BY unidades DESC LIMIT 5";
        try (PreparedStatement ps = conn.prepareStatement(sqlTop)) {
            ps.setTimestamp(1, Timestamp.valueOf(inicio));
            ps.setTimestamp(2, Timestamp.valueOf(finExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal ingresos = rs.getBigDecimal("ingresos");
                    lista.add(new DashboardTopPlatoDTO(
                            rs.getInt("id_producto"),
                            rs.getString("nombre"),
                            rs.getInt("unidades"),
                            ingresos != null ? ingresos.setScale(2, RoundingMode.HALF_UP)
                                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                    ));
                }
            }
        }
        return lista;
    }

    @Override
    public List<DashboardVentaRecienteDTO> obtenerVentasRecientesDia(
            Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo) throws SQLException {
        List<DashboardVentaRecienteDTO> lista = new ArrayList<>();
        String sql = "SELECT v.id_venta, "
                + "COALESCE(CONCAT(cp.serie, '-', cp.numero), CONCAT('V-', LPAD(v.id_venta, 6, '0'))) AS numero_comprobante, "
                + "COALESCE(cp.tipo_comprobante, 'TICKET') AS tipo_comprobante, "
                + "v.total, "
                + "v.metodo_pago AS medio_pago, "
                + "v.fecha_hora, "
                + "COALESCE(u.username, 'sistema') AS mozo "
                + "FROM venta v "
                + "LEFT JOIN comprobante_pago cp ON cp.id_venta = v.id_venta "
                + "LEFT JOIN usuario u ON v.id_usuario = u.id_usuario "
                + "WHERE v.estado = 'COMPLETADA' "
                + "  AND v.fecha_hora >= ? "
                + "  AND v.fecha_hora < ? "
                + "ORDER BY v.id_venta DESC LIMIT 10";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(inicio));
            ps.setTimestamp(2, Timestamp.valueOf(finExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal total = rs.getBigDecimal("total");
                    lista.add(new DashboardVentaRecienteDTO(
                            rs.getInt("id_venta"),
                            rs.getString("numero_comprobante"),
                            rs.getString("tipo_comprobante"),
                            total != null ? total.setScale(2, RoundingMode.HALF_UP)
                                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                            rs.getString("medio_pago"),
                            rs.getString("fecha_hora"),
                            rs.getString("mozo")
                    ));
                }
            }
        }
        return lista;
    }

    @Override
    public int contarTransaccionesCompletadas(Connection conn) throws SQLException {
        String sql = "SELECT COUNT(*) AS tx FROM venta WHERE estado = 'COMPLETADA'";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt("tx") : 0;
        }
    }

    @Override
    public BigDecimal obtenerTicketPromedioCompletadas(Connection conn) throws SQLException {
        String sql = "SELECT COALESCE(AVG(total), 0.00) AS prom FROM venta WHERE estado = 'COMPLETADA'";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                BigDecimal avg = rs.getBigDecimal("prom");
                if (avg != null && avg.compareTo(BigDecimal.ZERO) > 0) {
                    return avg.setScale(2, RoundingMode.HALF_UP);
                }
            }
        }
        return CERO;
    }

    @Override
    public DashboardTopPlatoDTO obtenerPlatoTopGlobal(Connection conn) throws SQLException {
        String sql = "SELECT p.id_producto, p.nombre, COALESCE(SUM(dv.cantidad), 0) AS unidades "
                + "FROM detalle_venta dv JOIN producto p ON dv.id_producto = p.id_producto "
                + "JOIN venta v ON dv.id_venta = v.id_venta WHERE v.estado = 'COMPLETADA' "
                + "GROUP BY p.id_producto, p.nombre ORDER BY unidades DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return new DashboardTopPlatoDTO(
                        rs.getInt("id_producto"),
                        rs.getString("nombre"),
                        rs.getInt("unidades"),
                        CERO);
            }
        }
        return new DashboardTopPlatoDTO(0, "Sin ventas registradas", 0, CERO);
    }

    @Override
    public Map<String, BigDecimal> obtenerVentasPorHoraGlobal(Connection conn) throws SQLException {
        Map<String, BigDecimal> ventasPorHora = new TreeMap<>();
        String sql = "SELECT DATE_FORMAT(fecha_hora, '%H:00') AS hora, COALESCE(SUM(total), 0.00) AS monto "
                + "FROM venta WHERE estado = 'COMPLETADA' GROUP BY DATE_FORMAT(fecha_hora, '%H:00') ORDER BY hora ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ventasPorHora.put(rs.getString("hora"), leerMoneda(rs, "monto"));
            }
        }
        return ventasPorHora;
    }

    @Override
    public List<VentaMozoResumenDTO> listarVentasPorMozo(Connection conn) throws SQLException {
        List<VentaMozoResumenDTO> lista = new ArrayList<>();
        String sql = "SELECT COALESCE(u.username, 'admin') AS usr, COALESCE(u.codigo_rol, 'CAJERO') AS rol, "
                + "COUNT(v.id_venta) AS pedidos, COALESCE(SUM(v.total), 0.00) AS total_ventas, "
                + "COALESCE(AVG(v.total), 0.00) AS prom "
                + "FROM venta v LEFT JOIN usuario u ON v.id_usuario = u.id_usuario "
                + "WHERE v.estado = 'COMPLETADA' GROUP BY v.id_usuario, u.username, u.codigo_rol "
                + "ORDER BY total_ventas DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(new VentaMozoResumenDTO(
                        rs.getString("usr"),
                        rs.getString("rol"),
                        rs.getInt("pedidos"),
                        leerMoneda(rs, "total_ventas"),
                        leerMoneda(rs, "prom")));
            }
        }
        return lista;
    }

    @Override
    public List<RentabilidadProductoRawDTO> listarRentabilidadProductos(Connection conn) throws SQLException {
        List<RentabilidadProductoRawDTO> lista = new ArrayList<>();
        String sql = "SELECT p.nombre, p.precio_venta, p.costo_estimado, "
                + "COALESCE(SUM(r.cantidad_necesaria * i.costo_unitario), 0.00) AS costo_receta "
                + "FROM producto p "
                + "LEFT JOIN receta r ON p.id_producto = r.id_producto "
                + "LEFT JOIN insumo i ON r.id_insumo = i.id_insumo "
                + "GROUP BY p.id_producto, p.nombre, p.precio_venta, p.costo_estimado "
                + "ORDER BY p.id_producto ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(new RentabilidadProductoRawDTO(
                        rs.getString("nombre"),
                        leerMoneda(rs, "precio_venta"),
                        rs.getBigDecimal("costo_estimado"),
                        rs.getBigDecimal("costo_receta")));
            }
        }
        return lista;
    }

    @Override
    public List<VencimientoPersonalRawDTO> listarVencimientosPersonal(Connection conn) throws SQLException {
        List<VencimientoPersonalRawDTO> lista = new ArrayList<>();

        String sqlUsuario = "SELECT COALESCE(NULLIF(nombre_completo, ''), username) AS nombre, "
                + "COALESCE(codigo_rol, 'PERSONAL') AS rol, fecha_vencimiento_contrato, fecha_vencimiento_carnet_sanidad "
                + "FROM usuario WHERE activo = 1";
        try (PreparedStatement ps = conn.prepareStatement(sqlUsuario);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                agregarVencimientoSiPresente(lista, rs.getString("nombre"), rs.getString("rol"),
                        "Contrato Laboral", rs.getDate("fecha_vencimiento_contrato"));
                agregarVencimientoSiPresente(lista, rs.getString("nombre"), rs.getString("rol"),
                        "Carné de Sanidad", rs.getDate("fecha_vencimiento_carnet_sanidad"));
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Aviso consultando vencimientos en usuario", e);
        }

        String sqlEmp = "SELECT CONCAT(nombres, ' ', apellidos) AS nombre, cargo, "
                + "fecha_vencimiento_contrato, fecha_vencimiento_carnet_sanidad "
                + "FROM empleado WHERE estado = 1";
        try (PreparedStatement ps = conn.prepareStatement(sqlEmp);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                agregarVencimientoSiPresente(lista, rs.getString("nombre"), rs.getString("cargo"),
                        "Contrato Laboral", rs.getDate("fecha_vencimiento_contrato"));
                agregarVencimientoSiPresente(lista, rs.getString("nombre"), rs.getString("cargo"),
                        "Carné de Sanidad", rs.getDate("fecha_vencimiento_carnet_sanidad"));
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Aviso consultando vencimientos en empleado", e);
        }

        String sqlDocs = "SELECT COALESCE(NULLIF(TRIM(u.nombre_completo), ''), "
                + "NULLIF(TRIM(CONCAT(COALESCE(e.nombres, ''), ' ', COALESCE(e.apellidos, ''))), ''), "
                + "u.username) AS nombre, "
                + "COALESCE(NULLIF(TRIM(u.cargo), ''), r.nombre, u.codigo_rol, 'PERSONAL') AS cargo, "
                + "d.tipo_documento, d.nombre_archivo, d.fecha_vencimiento "
                + "FROM documento_empleado d "
                + "JOIN usuario u ON d.id_usuario = u.id_usuario "
                + "LEFT JOIN rol r ON u.id_rol = r.id_rol "
                + "LEFT JOIN empleado e ON u.id_empleado = e.id_empleado "
                + "WHERE u.activo = 1 AND d.fecha_vencimiento IS NOT NULL";
        try (PreparedStatement ps = conn.prepareStatement(sqlDocs);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String tipoDoc = rs.getString("tipo_documento");
                String nombreArchivo = rs.getString("nombre_archivo");
                String etiquetaDoc = (tipoDoc != null ? tipoDoc.replace('_', ' ') : "Documento")
                        + (nombreArchivo != null && !nombreArchivo.isBlank() ? " (" + nombreArchivo + ")" : "");
                agregarVencimientoSiPresente(lista, rs.getString("nombre"), rs.getString("cargo"),
                        etiquetaDoc, rs.getDate("fecha_vencimiento"));
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Aviso consultando vencimientos en documento_empleado", e);
        }

        return lista;
    }

    @Override
    public List<ReporteAvanzadoFilaRawDTO> consultarVentasPorMedioPagoRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException {
        String sql = "SELECT metodo_pago AS nom, COUNT(*) AS cant, SUM(subtotal) AS sec, SUM(total) AS prin "
                + "FROM venta WHERE DATE(fecha_hora) BETWEEN ? AND ? GROUP BY metodo_pago ORDER BY prin DESC";
        return ejecutarConsultaAvanzadaRango(conn, sql, ini, fin);
    }

    @Override
    public List<ReporteAvanzadoFilaRawDTO> consultarVentasPorMozoRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException {
        String sql = "SELECT u.username AS nom, COUNT(v.id_venta) AS cant, SUM(v.subtotal) AS sec, SUM(v.total) AS prin "
                + "FROM venta v JOIN usuario u ON v.id_usuario = u.id_usuario "
                + "WHERE DATE(v.fecha_hora) BETWEEN ? AND ? GROUP BY u.id_usuario, u.username ORDER BY prin DESC";
        return ejecutarConsultaAvanzadaRango(conn, sql, ini, fin);
    }

    @Override
    public List<ReporteAvanzadoFilaRawDTO> consultarVentasPorProductoRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException {
        String sql = "SELECT p.nombre AS nom, SUM(dv.cantidad) AS cant, AVG(dv.precio_unitario) AS sec, SUM(dv.subtotal) AS prin "
                + "FROM detalle_venta dv JOIN producto p ON dv.id_producto = p.id_producto "
                + "JOIN venta v ON dv.id_venta = v.id_venta WHERE DATE(v.fecha_hora) BETWEEN ? AND ? "
                + "GROUP BY p.id_producto, p.nombre ORDER BY prin DESC";
        return ejecutarConsultaAvanzadaRango(conn, sql, ini, fin);
    }

    @Override
    public List<ReporteAvanzadoFilaRawDTO> consultarComprasPorProveedorRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException {
        String sql = "SELECT p.razon_social AS nom, COUNT(c.id_compra) AS cant, SUM(c.base_imponible) AS sec, SUM(c.total) AS prin "
                + "FROM compra c JOIN proveedor p ON c.id_proveedor = p.id_proveedor "
                + "WHERE c.fecha_emision BETWEEN ? AND ? GROUP BY p.id_proveedor, p.razon_social ORDER BY prin DESC";
        return ejecutarConsultaAvanzadaRango(conn, sql, ini, fin);
    }

    @Override
    public List<ReporteAvanzadoFilaRawDTO> consultarRentabilidadCarta(Connection conn) throws SQLException {
        String sql = "SELECT p.nombre AS nom, p.precio_venta, "
                + "COALESCE((SELECT SUM(r.cantidad_necesaria * i.costo_unitario) "
                + "FROM receta r JOIN insumo i ON r.id_insumo = i.id_insumo "
                + "WHERE r.id_producto = p.id_producto), 0.0) AS costo_receta "
                + "FROM producto p WHERE p.disponible = 1 ORDER BY p.precio_venta DESC";
        List<ReporteAvanzadoFilaRawDTO> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(new ReporteAvanzadoFilaRawDTO(
                        rs.getString("nom"),
                        1,
                        leerMoneda(rs, "precio_venta"),
                        leerMoneda(rs, "costo_receta")));
            }
        }
        return lista;
    }

    private static List<ReporteAvanzadoFilaRawDTO> ejecutarConsultaAvanzadaRango(
            Connection conn, String sql, LocalDate ini, LocalDate fin) throws SQLException {
        List<ReporteAvanzadoFilaRawDTO> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(ini));
            ps.setDate(2, Date.valueOf(fin));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(new ReporteAvanzadoFilaRawDTO(
                            rs.getString("nom"),
                            rs.getInt("cant"),
                            leerMoneda(rs, "sec"),
                            leerMoneda(rs, "prin")));
                }
            }
        }
        return lista;
    }

    private static void agregarVencimientoSiPresente(
            List<VencimientoPersonalRawDTO> lista,
            String nombre,
            String cargo,
            String documento,
            Date fechaSql) {
        if (fechaSql != null && nombre != null) {
            lista.add(new VencimientoPersonalRawDTO(nombre, cargo, documento, fechaSql.toLocalDate()));
        }
    }

    private static BigDecimal leerMoneda(ResultSet rs, String columna) throws SQLException {
        BigDecimal valor = rs.getBigDecimal(columna);
        return valor != null ? valor.setScale(2, RoundingMode.HALF_UP) : CERO;
    }
}
