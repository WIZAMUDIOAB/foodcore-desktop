package com.foodcore.dao;

import com.foodcore.model.dto.DatosRestauranteConfigDTO;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Acceso a datos para {@code configuracion_restaurante} y estado de Onboarding inicial.
 */
public interface ConfiguracionRestauranteDAO {

    Optional<DatosRestauranteConfigDTO> cargarConfiguracion(Connection conn) throws SQLException;

    void guardarConfiguracion(Connection conn, DatosRestauranteConfigDTO cfg) throws SQLException;

    void guardarConfiguracionOnboarding(
            Connection conn, String nombre, String direccion, String telefono, String ruc) throws SQLException;

    int contarConfiguraciones(Connection conn) throws SQLException;
}
