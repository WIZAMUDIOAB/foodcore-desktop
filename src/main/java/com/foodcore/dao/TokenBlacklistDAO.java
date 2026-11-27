package com.foodcore.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;

/**
 * Contrato DAO para persistencia y consulta de JWT revocados en {@code token_blacklist}.
 */
public interface TokenBlacklistDAO {

    /**
     * Registra un token JWT revocado en {@code token_blacklist}.
     */
    void insertarTokenRevocado(
            Connection conn,
            String jti,
            int idUsuario,
            int revocadoPor,
            String motivo,
            Instant expiraEn) throws SQLException;

    /**
     * Verifica si existe un registro en {@code token_blacklist} para el {@code jti} indicado.
     */
    boolean existeTokenRevocado(Connection conn, String jti) throws SQLException;
}
