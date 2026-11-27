package com.foodcore.dao.impl;

import com.foodcore.dao.ReporteDAO;

import com.foodcore.model.ResumenKpi;
import com.foodcore.model.dto.DashboardDiaKpiDTO;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.DashboardVentaRecienteDTO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class ReporteDAOImpl implements ReporteDAO {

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
}
