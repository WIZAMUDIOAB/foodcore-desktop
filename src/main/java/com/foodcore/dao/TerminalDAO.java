package com.foodcore.dao;

import com.foodcore.model.dto.TerminalCredencialDTO;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Contrato DAO para autenticación y heartbeat de terminales LAN (KDS/POS).
 */
public interface TerminalDAO {

    /**
     * Obtiene hash y estado activo de una terminal por su código único.
     */
    Optional<TerminalCredencialDTO> buscarCredencialPorCodigo(Connection conn, String codigo) throws SQLException;

    /**
     * Actualiza la marca de último heartbeat de la terminal autenticada.
     */
    void actualizarUltimoHeartbeat(Connection conn, String codigo) throws SQLException;
}
