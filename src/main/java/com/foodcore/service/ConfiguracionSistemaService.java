package com.foodcore.service;

import com.foodcore.dao.ConfiguracionImpresoraDAO;
import com.foodcore.dao.ConfiguracionRestauranteDAO;
import com.foodcore.dao.impl.ConfiguracionImpresoraDAOImpl;
import com.foodcore.dao.impl.ConfiguracionRestauranteDAOImpl;
import com.foodcore.model.ConfiguracionImpresora;
import com.foodcore.model.dto.DatosRestauranteConfigDTO;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Servicio de acceso a la configuración general del sistema. */
public class ConfiguracionSistemaService {

    public record RuteoImpresorasData(Map<Integer, String> categorias,
            List<ConfiguracionImpresora> asignaciones) {
        public RuteoImpresorasData {
            categorias = categorias != null ? Map.copyOf(categorias) : Map.of();
            asignaciones = asignaciones != null ? List.copyOf(asignaciones) : List.of();
        }
    }

    public record DatosRestauranteConfig(String nombreRestaurante, String direccion, String telefono,
            String ruc, String nombreImpresora) {
    }

    private final ConfiguracionImpresoraDAO configImpresoraDAO;
    private final ConfiguracionRestauranteDAO configRestauranteDAO;
    private final ConnectionSupplier connectionSupplier;

    public ConfiguracionSistemaService() {
        this(new ConfiguracionImpresoraDAOImpl(), new ConfiguracionRestauranteDAOImpl(), ConexionBD::getConnection);
    }

    public ConfiguracionSistemaService(ConfiguracionImpresoraDAO configImpresoraDAO,
                                       ConfiguracionRestauranteDAO configRestauranteDAO,
                                       ConnectionSupplier connectionSupplier) {
        this.configImpresoraDAO = Objects.requireNonNull(configImpresoraDAO, "ConfiguracionImpresoraDAO requerido");
        this.configRestauranteDAO = Objects.requireNonNull(configRestauranteDAO, "ConfiguracionRestauranteDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    public RuteoImpresorasData cargarRuteoImpresoras() throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return new RuteoImpresorasData(configImpresoraDAO.obtenerMapaNombreCategorias(conn),
                    configImpresoraDAO.listarTodas(conn));
        }
    }

    public void asignarImpresoraCategoria(int idCategoria, String nombreImpresora) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            configImpresoraDAO.guardarOActualizar(conn, idCategoria, nombreImpresora);
        }
    }

    public void eliminarImpresoraCategoria(int idCategoria) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            configImpresoraDAO.eliminarPorCategoria(conn, idCategoria);
        }
    }

    public Optional<DatosRestauranteConfig> cargarConfiguracionRestaurante() throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return configRestauranteDAO.cargarConfiguracion(conn)
                    .map(dto -> new DatosRestauranteConfig(
                            dto.nombreRestaurante(),
                            dto.direccion(),
                            dto.telefono(),
                            dto.ruc(),
                            dto.nombreImpresora()));
        }
    }

    public void guardarConfiguracionRestaurante(DatosRestauranteConfig cfg) throws SQLException {
        Objects.requireNonNull(cfg, "DatosRestauranteConfig requerido");
        try (Connection conn = connectionSupplier.getConnection()) {
            configRestauranteDAO.guardarConfiguracion(conn, new DatosRestauranteConfigDTO(
                    cfg.nombreRestaurante(),
                    cfg.direccion(),
                    cfg.telefono(),
                    cfg.ruc(),
                    cfg.nombreImpresora()));
        }
    }
}
