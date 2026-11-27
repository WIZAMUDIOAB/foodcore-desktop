package com.foodcore.dao.impl;

import com.foodcore.dao.HealthCheckDAO;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Implementación JDBC para evaluación de readiness (/health) de base de datos y Flyway.
 */
public class HealthCheckDAOImpl implements HealthCheckDAO {

    private static final Logger LOGGER = Logger.getLogger(HealthCheckDAOImpl.class.getName());

    @Override
    public ReadinessStatus evaluarReadiness() {
        try (Connection conn = ConexionBD.getConnection()) {
            return evaluarReadiness(conn);
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Readiness /health en espera de BD/Flyway", e);
            return new ReadinessStatus(false, 0);
        }
    }

    @Override
    public ReadinessStatus evaluarReadiness(Connection conn) {
        boolean dbOk = false;
        int migracionesAplicadas = 0;
        if (conn != null) {
            try {
                if (conn.isValid(2)) {
                    dbOk = true;
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1");
                         ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            migracionesAplicadas = rs.getInt(1);
                        }
                    }
                }
            } catch (Exception e) {
                LOGGER.log(Level.FINE, "BD o historial Flyway aún no disponible para /health", e);
            }
        }
        return new ReadinessStatus(dbOk, migracionesAplicadas);
    }

    @Override
    public String consultarVersionMysql(Connection conn) {
        if (conn == null) {
            return "N/D";
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT VERSION()");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return rs.getString(1);
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "No se pudo consultar versión de MySQL", e);
        }
        return "N/D";
    }

    @Override
    public String consultarUltimaMigracionFlyway(Connection conn) {
        if (conn == null) {
            return "N/D";
        }
        String sql = "SELECT version, description FROM flyway_schema_history "
                + "WHERE success = 1 ORDER BY installed_rank DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String ver = rs.getString("version");
                String desc = rs.getString("description");
                return "V" + ver + (desc != null && !desc.isBlank() ? " (" + desc + ")" : "");
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "No se pudo consultar última migración Flyway", e);
        }
        return "N/D";
    }
}
