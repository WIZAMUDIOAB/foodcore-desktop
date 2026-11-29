package com.foodcore.service;

import com.foodcore.dao.RolDAO;
import com.foodcore.dao.impl.RolDAOImpl;
import com.foodcore.model.Rol;
import com.foodcore.model.enums.Permiso;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

public class RolGestionService {

    private static final Logger LOGGER = Logger.getLogger(RolGestionService.class.getName());

    private final RolDAO rolDAO;
    private final JdbcTransactionManager.ConnectionSupplier connectionSupplier;

    public RolGestionService() {
        this(new RolDAOImpl(), ConexionBD::getConnection);
    }

    public RolGestionService(RolDAO rolDAO) {
        this(rolDAO, ConexionBD::getConnection);
    }

    public RolGestionService(RolDAO rolDAO, JdbcTransactionManager.ConnectionSupplier connectionSupplier) {
        this.rolDAO = Objects.requireNonNull(rolDAO, "rolDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "connectionSupplier requerido");
    }

    public List<Rol> listarTodos() {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("No se pudo establecer conexión con la base de datos.");
            }
            return rolDAO.listarTodos(conn);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error consultando lista de roles", ex);
            throw new IllegalStateException("Error consultando lista de roles: " + ex.getMessage(), ex);
        }
    }

    public Set<Permiso> obtenerPermisosPorRol(String codigoRol) {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("No se pudo establecer conexión con la base de datos.");
            }
            return rolDAO.obtenerPermisosPorRol(conn, codigoRol);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error consultando permisos del rol " + codigoRol, ex);
            throw new IllegalStateException(
                    "Error consultando permisos del rol " + codigoRol + ": " + ex.getMessage(), ex);
        }
    }

    public void actualizarPermisosRol(String codigoRol, Set<Permiso> permisos) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("No se pudo establecer conexión con la base de datos.");
            }
            rolDAO.actualizarPermisosRol(conn, codigoRol, permisos);
        }
    }

    public void crearRol(String codigo, String nombre, String descripcion) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("No se pudo establecer conexión con la base de datos.");
            }
            rolDAO.crearRol(conn, codigo, nombre, descripcion);
        }
    }
}
