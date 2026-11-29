package com.foodcore.dao.impl;

import com.foodcore.dao.TokenBlacklistDAO;
import com.foodcore.security.ActorContext;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;

/**
 * Implementación JDBC de {@link TokenBlacklistDAO} sobre la tabla {@code token_blacklist}.
 */
public class TokenBlacklistDAOImpl implements TokenBlacklistDAO {

    @Override
    public void insertarTokenRevocado(
            Connection conn,
            String jti,
            int idUsuario,
            int revocadoPor,
            String motivo,
            Instant expiraEn) throws SQLException {
        String sql = "INSERT IGNORE INTO token_blacklist (token_jti, id_usuario, revocado_por, motivo, expira_en) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, jti);
            ps.setInt(2, ActorContext.requireUserId(idUsuario, "token_blacklist.id_usuario"));
            if (revocadoPor > 0) {
                ps.setInt(3, revocadoPor);
            } else {
                ps.setNull(3, Types.INTEGER);
            }
            ps.setString(4, motivo);
            ps.setTimestamp(5, expiraEn != null ? Timestamp.from(expiraEn) : null);
            ps.executeUpdate();
        }
    }

    @Override
    public boolean existeTokenRevocado(Connection conn, String jti) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM token_blacklist WHERE token_jti = ? LIMIT 1")) {
            ps.setString(1, jti);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
