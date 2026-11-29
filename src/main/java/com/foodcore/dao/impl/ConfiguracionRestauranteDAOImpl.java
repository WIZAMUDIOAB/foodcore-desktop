package com.foodcore.dao.impl;

import com.foodcore.dao.ConfiguracionRestauranteDAO;
import com.foodcore.model.dto.DatosRestauranteConfigDTO;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Implementación JDBC de {@link ConfiguracionRestauranteDAO} en {@code com.foodcore.dao.impl}.
 */
public class ConfiguracionRestauranteDAOImpl implements ConfiguracionRestauranteDAO {

    private static final String SQL_CARGAR_CONFIG =
            "SELECT nombre_restaurante, direccion, telefono, ruc, nombre_impresora "
                    + "FROM configuracion_restaurante WHERE id_config = 1";

    private static final String SQL_GUARDAR_CONFIG =
            "INSERT INTO configuracion_restaurante "
                    + "(id_config, nombre_restaurante, direccion, telefono, ruc, nombre_impresora) "
                    + "VALUES (1, ?, ?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE nombre_restaurante = VALUES(nombre_restaurante), "
                    + "direccion = VALUES(direccion), telefono = VALUES(telefono), "
                    + "ruc = VALUES(ruc), nombre_impresora = VALUES(nombre_impresora)";

    private static final String SQL_GUARDAR_ONBOARDING =
            "INSERT INTO configuracion_restaurante "
                    + "(id_config, nombre_restaurante, direccion, telefono, ruc, nombre_impresora) "
                    + "VALUES (1, ?, ?, ?, ?, 'EPSON-TM-T20III') "
                    + "ON DUPLICATE KEY UPDATE "
                    + "nombre_restaurante = VALUES(nombre_restaurante), "
                    + "direccion = VALUES(direccion), "
                    + "telefono = VALUES(telefono), "
                    + "ruc = VALUES(ruc)";

    @Override
    public Optional<DatosRestauranteConfigDTO> cargarConfiguracion(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SQL_CARGAR_CONFIG);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return Optional.empty();
            }
            return Optional.of(new DatosRestauranteConfigDTO(
                    rs.getString("nombre_restaurante"),
                    rs.getString("direccion"),
                    rs.getString("telefono"),
                    rs.getString("ruc"),
                    rs.getString("nombre_impresora")));
        }
    }

    @Override
    public void guardarConfiguracion(Connection conn, DatosRestauranteConfigDTO cfg) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SQL_GUARDAR_CONFIG)) {
            ps.setString(1, cfg.nombreRestaurante());
            ps.setString(2, cfg.direccion());
            ps.setString(3, cfg.telefono());
            ps.setString(4, cfg.ruc());
            ps.setString(5, cfg.nombreImpresora());
            ps.executeUpdate();
        }
    }

    @Override
    public void guardarConfiguracionOnboarding(
            Connection conn, String nombre, String direccion, String telefono, String ruc) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SQL_GUARDAR_ONBOARDING)) {
            ps.setString(1, nombre);
            ps.setString(2, direccion);
            ps.setString(3, telefono);
            ps.setString(4, ruc);
            ps.executeUpdate();
        }
    }

    @Override
    public int contarConfiguraciones(Connection conn) throws SQLException {
        String sql = "SELECT COUNT(*) FROM configuracion_restaurante";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }
}
