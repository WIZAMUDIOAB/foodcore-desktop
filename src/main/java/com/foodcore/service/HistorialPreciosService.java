package com.foodcore.service;

import com.foodcore.dao.HistorialPrecioDAO;
import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.dao.impl.HistorialPrecioDAOImpl;
import com.foodcore.dao.impl.InsumoDAOImpl;
import com.foodcore.model.HistorialPrecio;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public class HistorialPreciosService {

    /**
     * Proveedor de conexión JDBC para desacoplar pruebas unitarias del pool global.
     */
    @FunctionalInterface
    public interface ConexionSupplier {
        Connection get() throws SQLException;
    }

    private final HistorialPrecioDAO historialDAO;
    private final ProductoDAO productoDAO;
    private final InsumoDAO insumoDAO;
    private final ConexionSupplier conexionSupplier;

    public HistorialPreciosService() {
        this(new HistorialPrecioDAOImpl(), new ProductoDAOImpl(), new InsumoDAOImpl(), ConexionBD::getConnection);
    }

    public HistorialPreciosService(HistorialPrecioDAO historialDAO,
                                   ProductoDAO productoDAO,
                                   InsumoDAO insumoDAO,
                                   ConexionSupplier conexionSupplier) {
        this.historialDAO = historialDAO != null ? historialDAO : new HistorialPrecioDAOImpl();
        this.productoDAO = productoDAO != null ? productoDAO : new ProductoDAOImpl();
        this.insumoDAO = insumoDAO != null ? insumoDAO : new InsumoDAOImpl();
        this.conexionSupplier = conexionSupplier != null ? conexionSupplier : ConexionBD::getConnection;
    }

    public record CatalogoPreciosData(List<Producto> productos, List<Insumo> insumos) {
        public CatalogoPreciosData {
            productos = productos != null ? List.copyOf(productos) : List.of();
            insumos = insumos != null ? List.copyOf(insumos) : List.of();
        }
    }

    public List<HistorialPrecio> listarHistorial() throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            return historialDAO.listarTodos(conn);
        }
    }

    public CatalogoPreciosData listarCatalogosPrecios() throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            return new CatalogoPreciosData(productoDAO.listarTodos(conn), insumoDAO.listarTodos(conn));
        }
    }
}
