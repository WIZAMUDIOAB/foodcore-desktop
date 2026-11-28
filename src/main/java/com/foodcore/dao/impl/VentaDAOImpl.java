package com.foodcore.dao.impl;

import com.foodcore.dao.VentaDAO;
import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Venta;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Implementación canónica de {@link VentaDAO} en paquete {@code com.foodcore.dao.impl}
 * según SPEC-FOODCORE-v1.0 (§15.4, R-01) y SPEC-FOODCORE-v4.3.0 (§1.1).
 */
public class VentaDAOImpl implements VentaDAO {

    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");

    @Override
    public int insertarVenta(Connection conn, Venta venta) throws SQLException {
        if (venta == null || venta.getTotal() == null || venta.getTotal().compareTo(BigDecimal.ZERO) <= 0) {
            throw new SQLException("El total de la venta debe ser estrictamente mayor a cero.");
        }

        String idemKey = venta.getIdempotencyKey();
        if (idemKey != null && !idemKey.isBlank()) {
            String checkSql = "SELECT id_venta FROM venta WHERE idempotency_key = ?";
            try (PreparedStatement checkPs = conn.prepareStatement(checkSql)) {
                checkPs.setString(1, idemKey.trim());
                try (ResultSet rs = checkPs.executeQuery()) {
                    if (rs.next()) {
                        int idExistente = rs.getInt("id_venta");
                        venta.setIdVenta(idExistente);
                        return idExistente;
                    }
                }
            }
        }

        LocalDateTime fechaVenta = venta.getFechaHora() != null
                ? venta.getFechaHora()
                : LocalDateTime.now(ZONA_LIMA);
        venta.setFechaHora(fechaVenta);

        String sql = "INSERT INTO venta (id_pedido, id_caja, id_usuario, id_cliente, subtotal, igv, descuento, descuento_puntos, total, "
                + "metodo_pago, monto_recibido, vuelto, estado, idempotency_key, fecha_hora) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            if (venta.getIdPedido() != null) {
                ps.setInt(1, venta.getIdPedido());
            } else {
                ps.setNull(1, Types.INTEGER);
            }
            ps.setInt(2, venta.getIdCaja());
            ps.setInt(3, venta.getIdUsuario());
            if (venta.getIdCliente() != null) {
                ps.setInt(4, venta.getIdCliente());
            } else {
                ps.setNull(4, Types.INTEGER);
            }
            ps.setBigDecimal(5, venta.getSubtotal() != null ? venta.getSubtotal() : venta.getTotal());
            ps.setBigDecimal(6, venta.getIgv() != null ? venta.getIgv() : BigDecimal.ZERO);
            ps.setBigDecimal(7, venta.getDescuento() != null ? venta.getDescuento() : BigDecimal.ZERO);
            ps.setBigDecimal(8, venta.getDescuentoPuntos() != null ? venta.getDescuentoPuntos() : BigDecimal.ZERO);
            ps.setBigDecimal(9, venta.getTotal());
            ps.setString(10, venta.getMetodoPago() != null ? venta.getMetodoPago() : "EFECTIVO");
            ps.setBigDecimal(11, venta.getMontoRecibido() != null ? venta.getMontoRecibido() : venta.getTotal());
            ps.setBigDecimal(12, venta.getVuelto() != null ? venta.getVuelto() : BigDecimal.ZERO);
            ps.setString(13, venta.getEstado() != null ? venta.getEstado() : "COMPLETADA");
            ps.setString(14, idemKey != null ? idemKey.trim() : null);
            ps.setTimestamp(15, Timestamp.valueOf(fechaVenta));

            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    int id = rs.getInt(1);
                    venta.setIdVenta(id);
                    return id;
                }
            }
        }
        throw new SQLException("No se pudo obtener el ID generado para la venta.");
    }

    @Override
    public void insertarDetalleVenta(Connection conn, DetalleVenta detalle) throws SQLException {
        if (detalle == null || detalle.getCantidad() <= 0 || detalle.getIdProducto() <= 0
                || detalle.getPrecioUnitario() == null || detalle.getSubtotal() == null) {
            throw new SQLException("Detalle de venta inválido: cantidad, producto y montos deben ser válidos.");
        }
        String sql = "INSERT INTO detalle_venta (id_venta, id_producto, cantidad, precio_unitario, subtotal, "
                + "id_variante, nombre_variante, modificadores_texto, id_combo, combo_componentes_texto) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, detalle.getIdVenta());
            ps.setInt(2, detalle.getIdProducto());
            ps.setInt(3, detalle.getCantidad());
            ps.setBigDecimal(4, detalle.getPrecioUnitario());
            ps.setBigDecimal(5, detalle.getSubtotal());
            if (detalle.getIdVariante() != null && detalle.getIdVariante() > 0) {
                ps.setInt(6, detalle.getIdVariante());
            } else {
                ps.setNull(6, java.sql.Types.INTEGER);
            }
            if (detalle.getNombreVariante() != null && !detalle.getNombreVariante().isBlank()) {
                ps.setString(7, detalle.getNombreVariante().trim());
            } else {
                ps.setNull(7, java.sql.Types.VARCHAR);
            }
            String mods = com.foodcore.util.FormatoPersonalizacionUtil.normalizarModificadoresDetalle(
                    detalle.getModificadoresSeleccionados(), detalle.getModificadoresTexto());
            if (!mods.isEmpty()) {
                ps.setString(8, mods);
            } else {
                ps.setNull(8, java.sql.Types.VARCHAR);
            }
            if (detalle.getIdCombo() != null && detalle.getIdCombo() > 0) {
                ps.setInt(9, detalle.getIdCombo());
            } else {
                ps.setNull(9, java.sql.Types.INTEGER);
            }
            if (detalle.getComboComponentesTexto() != null && !detalle.getComboComponentesTexto().isBlank()) {
                ps.setString(10, detalle.getComboComponentesTexto().trim());
            } else {
                ps.setNull(10, java.sql.Types.VARCHAR);
            }
            ps.executeUpdate();
        }
    }

    @Override
    public void insertarComprobante(Connection conn, ComprobantePago comprobante) throws SQLException {
        String sql = "INSERT INTO comprobante_pago (id_venta, tipo_comprobante, serie, numero, total) VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, comprobante.getIdVenta());
            ps.setString(2, comprobante.getTipoComprobante());
            ps.setString(3, comprobante.getSerie());
            ps.setString(4, comprobante.getNumero());
            ps.setBigDecimal(5, comprobante.getTotal());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    comprobante.setIdComprobante(rs.getInt(1));
                }
            }
        }
    }

    @Override
    public List<Venta> listarVentasConFiltro(Connection conn, LocalDate desde, LocalDate hasta, String textoBusqueda)
            throws SQLException {
        List<Venta> lista = new ArrayList<>();
        String filtro = textoBusqueda != null && !textoBusqueda.isBlank()
                ? "%" + escaparLike(textoBusqueda.trim().toLowerCase(Locale.ROOT)) + "%" : null;
        String sql = "SELECT * FROM venta "
                + "WHERE (? IS NULL OR fecha_hora >= ?) "
                + "  AND (? IS NULL OR fecha_hora < ?) "
                + "  AND (? IS NULL OR CAST(id_venta AS CHAR) LIKE ? ESCAPE '\\\\' "
                + "       OR LOWER(metodo_pago) LIKE ? ESCAPE '\\\\' "
                + "       OR LOWER(estado) LIKE ? ESCAPE '\\\\') "
                + "ORDER BY fecha_hora DESC, id_venta DESC LIMIT 200";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (desde != null) {
                Timestamp tsDesde = Timestamp.valueOf(desde.atStartOfDay());
                ps.setTimestamp(1, tsDesde);
                ps.setTimestamp(2, tsDesde);
            } else {
                ps.setNull(1, Types.TIMESTAMP);
                ps.setNull(2, Types.TIMESTAMP);
            }
            if (hasta != null) {
                Timestamp tsHastaExcl = Timestamp.valueOf(hasta.plusDays(1).atStartOfDay());
                ps.setTimestamp(3, tsHastaExcl);
                ps.setTimestamp(4, tsHastaExcl);
            } else {
                ps.setNull(3, Types.TIMESTAMP);
                ps.setNull(4, Types.TIMESTAMP);
            }
            if (filtro != null) {
                ps.setString(5, filtro);
                ps.setString(6, filtro);
                ps.setString(7, filtro);
                ps.setString(8, filtro);
            } else {
                ps.setNull(5, Types.VARCHAR);
                ps.setNull(6, Types.VARCHAR);
                ps.setNull(7, Types.VARCHAR);
                ps.setNull(8, Types.VARCHAR);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(mapearVentaCompleta(rs));
                }
            }
        }
        return lista;
    }

    private static String escaparLike(String valor) {
        return valor
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    @Override
    public Optional<Venta> buscarVentaPorId(Connection conn, int idVenta) throws SQLException {
        String sql = "SELECT * FROM venta WHERE id_venta = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idVenta);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearVentaCompleta(rs));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<ComprobantePago> buscarComprobantePorVenta(Connection conn, int idVenta) throws SQLException {
        String sql = "SELECT id_comprobante, id_venta, tipo_comprobante, serie, numero, total "
                + "FROM comprobante_pago WHERE id_venta = ? ORDER BY id_comprobante DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idVenta);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ComprobantePago comp = new ComprobantePago();
                    comp.setIdComprobante(rs.getInt("id_comprobante"));
                    comp.setIdVenta(rs.getInt("id_venta"));
                    comp.setTipoComprobante(rs.getString("tipo_comprobante"));
                    comp.setSerie(rs.getString("serie"));
                    comp.setNumero(rs.getString("numero"));
                    comp.setTotal(rs.getBigDecimal("total"));
                    return Optional.of(comp);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Venta> buscarPorIdempotencyKey(Connection conn, String idempotencyKey) throws SQLException {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT * FROM venta WHERE idempotency_key = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, idempotencyKey.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearVentaCompleta(rs));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public List<DetalleVenta> listarDetallesPorVenta(Connection conn, int idVenta) throws SQLException {
        List<DetalleVenta> lista = new ArrayList<>();
        String sql = "SELECT dv.*, COALESCE(p.nombre, CONCAT('Producto #', dv.id_producto)) AS nombre_producto "
                + "FROM detalle_venta dv "
                + "LEFT JOIN producto p ON dv.id_producto = p.id_producto "
                + "WHERE dv.id_venta = ? ORDER BY dv.id_detalle_venta ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idVenta);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    DetalleVenta dv = new DetalleVenta();
                    dv.setIdDetalleVenta(rs.getInt("id_detalle_venta"));
                    dv.setIdVenta(rs.getInt("id_venta"));
                    dv.setIdProducto(rs.getInt("id_producto"));
                    dv.setNombreProducto(rs.getString("nombre_producto"));
                    dv.setCantidad(rs.getInt("cantidad"));
                    dv.setPrecioUnitario(rs.getBigDecimal("precio_unitario"));
                    dv.setSubtotal(rs.getBigDecimal("subtotal"));
                    int idVar = rs.getInt("id_variante");
                    dv.setIdVariante(rs.wasNull() ? null : idVar);
                    dv.setNombreVariante(rs.getString("nombre_variante"));
                    dv.setModificadoresTexto(rs.getString("modificadores_texto"));
                    int idCombo = rs.getInt("id_combo");
                    dv.setIdCombo(rs.wasNull() ? null : idCombo);
                    dv.setComboComponentesTexto(rs.getString("combo_componentes_texto"));
                    String estadoDet = ResultSetColumnHelper.getStringIfPresent(rs, "estado");
                    dv.setEstado(estadoDet != null ? estadoDet : "COMPLETADO");
                    LocalDateTime fechaDev = ResultSetColumnHelper.getLocalDateTimeIfPresent(rs, "fecha_devolucion");
                    if (fechaDev != null) {
                        dv.setFechaDevolucion(fechaDev);
                    }
                    dv.setMotivoDevolucion(ResultSetColumnHelper.getStringIfPresent(rs, "motivo_devolucion"));
                    lista.add(dv);
                }
            }
        }
        return lista;
    }

    @Override
    public int marcarDetalleDevuelto(Connection conn, int idDetalleVenta, String motivo) throws SQLException {
        String sql = "UPDATE detalle_venta SET estado = 'DEVUELTO', fecha_devolucion = NOW(), "
                + "motivo_devolucion = ? WHERE id_detalle_venta = ? AND estado <> 'DEVUELTO'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, motivo);
            ps.setInt(2, idDetalleVenta);
            return ps.executeUpdate();
        }
    }

    @Override
    public void actualizarTotalesVentaPorDevolucion(Connection conn, int idVenta, BigDecimal nuevoSubtotal,
                                                    BigDecimal nuevoIgv, BigDecimal nuevoTotal,
                                                    String nuevoEstado) throws SQLException {
        String sql = "UPDATE venta SET subtotal = ?, igv = ?, total = ?, estado = ? WHERE id_venta = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, nuevoSubtotal);
            ps.setBigDecimal(2, nuevoIgv);
            ps.setBigDecimal(3, nuevoTotal);
            ps.setString(4, nuevoEstado);
            ps.setInt(5, idVenta);
            ps.executeUpdate();
        }
    }

    private Venta mapearVentaCompleta(ResultSet rs) throws SQLException {
        Venta v = new Venta();
        v.setIdVenta(rs.getInt("id_venta"));
        int idPed = rs.getInt("id_pedido");
        v.setIdPedido(rs.wasNull() ? null : idPed);
        v.setIdCaja(rs.getInt("id_caja"));
        v.setIdUsuario(rs.getInt("id_usuario"));
        int idCli = rs.getInt("id_cliente");
        v.setIdCliente(rs.wasNull() ? null : idCli);
        Timestamp fh = rs.getTimestamp("fecha_hora");
        if (fh != null) {
            v.setFechaHora(fh.toLocalDateTime());
        }
        v.setSubtotal(rs.getBigDecimal("subtotal"));
        v.setIgv(rs.getBigDecimal("igv"));
        BigDecimal descuento = ResultSetColumnHelper.getBigDecimalIfPresent(rs, "descuento");
        v.setDescuento(descuento != null ? descuento : BigDecimal.ZERO);
        v.setDescuentoPuntos(ResultSetColumnHelper.getBigDecimalIfPresent(rs, "descuento_puntos"));
        v.setTotal(rs.getBigDecimal("total"));
        v.setMetodoPago(rs.getString("metodo_pago"));
        v.setMontoRecibido(rs.getBigDecimal("monto_recibido"));
        v.setVuelto(rs.getBigDecimal("vuelto"));
        v.setEstado(rs.getString("estado"));
        v.setIdempotencyKey(ResultSetColumnHelper.getStringIfPresent(rs, "idempotency_key"));
        return v;
    }

    @Override
    public List<Venta> listarVentasDelDia(Connection conn) throws SQLException {
        List<Venta> lista = new ArrayList<>();
        LocalDate hoyLima = LocalDate.now(ZONA_LIMA);
        String sql = "SELECT * FROM venta "
                + "WHERE fecha_hora >= ? "
                + "  AND fecha_hora < ? "
                + "ORDER BY fecha_hora DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(hoyLima.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(hoyLima.plusDays(1).atStartOfDay()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(mapearVentaCompleta(rs));
                }
            }
        }
        return lista;
    }

    @Override
    public int obtenerSiguienteCorrelativoComprobante(Connection conn) throws SQLException {
        String sql = "SELECT COALESCE(MAX(id_comprobante), 0) + 1 FROM comprobante_pago";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return Math.max(1, rs.getInt(1));
            }
        }
        return 1;
    }

    @Override
    public Optional<Venta> bloquearVentaParaAnulacion(Connection conn, int idVenta) throws SQLException {
        String sql = "SELECT id_caja, id_cliente, total, metodo_pago, estado, fecha_hora "
                + "FROM venta WHERE id_venta = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idVenta);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                Venta venta = new Venta();
                venta.setIdVenta(idVenta);
                venta.setIdCaja(rs.getInt("id_caja"));
                int rawCliente = rs.getInt("id_cliente");
                venta.setIdCliente(rs.wasNull() || rawCliente <= 0 ? null : rawCliente);
                BigDecimal total = rs.getBigDecimal("total");
                venta.setTotal(total != null ? total : BigDecimal.ZERO);
                venta.setMetodoPago(rs.getString("metodo_pago"));
                venta.setEstado(rs.getString("estado"));
                Timestamp ts = rs.getTimestamp("fecha_hora");
                if (ts != null) {
                    venta.setFechaHora(ts.toLocalDateTime());
                }
                return Optional.of(venta);
            }
        }
    }

    @Override
    public int marcarVentaAnulada(Connection conn, int idVenta) throws SQLException {
        String sql = "UPDATE venta SET estado = 'ANULADA' WHERE id_venta = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idVenta);
            return ps.executeUpdate();
        }
    }

    @Override
    public List<DetalleVenta> listarDetallesNoDevueltos(Connection conn, int idVenta) throws SQLException {
        String sql = "SELECT id_producto, id_combo, cantidad FROM detalle_venta "
                + "WHERE id_venta = ? AND COALESCE(estado, 'COMPLETADO') <> 'DEVUELTO'";
        List<DetalleVenta> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idVenta);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    DetalleVenta dv = new DetalleVenta();
                    dv.setIdVenta(idVenta);
                    dv.setIdProducto(rs.getInt("id_producto"));
                    int rawCombo = rs.getInt("id_combo");
                    dv.setIdCombo(rs.wasNull() || rawCombo <= 0 ? null : rawCombo);
                    dv.setCantidad(rs.getInt("cantidad"));
                    lista.add(dv);
                }
            }
        }
        return lista;
    }
}
