package com.foodcore.dao;

import com.foodcore.model.dto.KardexMovimientoVistaDTO;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * Acceso a datos de consulta consolidada del Kárdex de insumos.
 */
public interface KardexDAO {

    List<String> listarNombresInsumos(Connection conn) throws SQLException;

    List<KardexMovimientoVistaDTO> listarMovimientosRecientes(Connection conn, int limite) throws SQLException;
}
