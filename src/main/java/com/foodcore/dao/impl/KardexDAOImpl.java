package com.foodcore.dao.impl;

import com.foodcore.dao.KardexDAO;
import com.foodcore.model.dto.KardexMovimientoVistaDTO;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * Implementación JDBC de {@link KardexDAO} en {@code com.foodcore.dao.impl}.
 */
public class KardexDAOImpl implements KardexDAO {

    private static final int LIMITE_POR_DEFECTO = 5000;

    @Override
    public List<String> listarNombresInsumos(Connection conn) throws SQLException {
        String sql = "SELECT nombre FROM insumo ORDER BY nombre";
        List<String> nombres = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                nombres.add(rs.getString("nombre"));
            }
        }
        return nombres;
    }

    @Override
    public List<KardexMovimientoVistaDTO> listarMovimientosRecientes(Connection conn, int limite)
            throws SQLException {
        int lim = limite > 0 ? limite : LIMITE_POR_DEFECTO;
        String sql = "SELECT k.created_at, k.tipo_movimiento, k.referencia_tipo, "
                + "i.nombre AS insumo_nombre, i.unidad_medida, "
                + "k.cantidad, k.saldo_posterior, COALESCE(u.username, 'admin') AS usuario "
                + "FROM kardex_movimiento k "
                + "JOIN insumo i ON k.id_insumo = i.id_insumo "
                + "LEFT JOIN usuario u ON k.id_usuario = u.id_usuario "
                + "ORDER BY k.created_at DESC, k.id_kardex DESC LIMIT ?";
        List<KardexMovimientoVistaDTO> filas = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, lim);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp("created_at");
                    filas.add(new KardexMovimientoVistaDTO(
                            ts != null ? ts.toLocalDateTime() : null,
                            rs.getString("tipo_movimiento"),
                            rs.getString("referencia_tipo"),
                            rs.getString("insumo_nombre"),
                            rs.getString("unidad_medida"),
                            rs.getBigDecimal("cantidad"),
                            rs.getBigDecimal("saldo_posterior"),
                            rs.getString("usuario")
                    ));
                }
            }
        }
        return filas;
    }
}
