package com.foodcore.dao.impl;

import com.foodcore.dao.TerminalDAO;
import com.foodcore.model.dto.TerminalCredencialDTO;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Implementación JDBC de {@link TerminalDAO} sobre la tabla {@code terminal}.
 */
public class TerminalDAOImpl implements TerminalDAO {

    @Override
    public Optional<TerminalCredencialDTO> buscarCredencialPorCodigo(Connection conn, String codigo) throws SQLException {
        String sql = "SELECT secreto_hash, activo FROM terminal WHERE codigo = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, codigo);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new TerminalCredencialDTO(
                        rs.getString("secreto_hash"),
                        rs.getBoolean("activo")));
            }
        }
    }

    @Override
    public void actualizarUltimoHeartbeat(Connection conn, String codigo) throws SQLException {
        try (PreparedStatement psUpd = conn.prepareStatement(
                "UPDATE terminal SET ultimo_heartbeat = NOW() WHERE codigo = ?")) {
            psUpd.setString(1, codigo);
            psUpd.executeUpdate();
        }
    }
}
