package com.foodcore.service;

import com.foodcore.dao.ComboDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.dao.ProductoPersonalizacionDAO;
import com.foodcore.dao.impl.ComboDAOImpl;
import com.foodcore.dao.impl.ProductoPersonalizacionDAOImpl;
import com.foodcore.model.Producto;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Servicio de negocio para la comanda de salón (Mozo): expone el catálogo de
 * productos disponibles enriquecido con sus variantes y modificadores.
 */
public class MozoOrdenService {

    /**
     * Proveedor de conexión JDBC para desacoplar pruebas unitarias del pool global.
     */
    @FunctionalInterface
    public interface ConexionSupplier {
        Connection get() throws SQLException;
    }

    private static final Logger LOGGER = Logger.getLogger(MozoOrdenService.class.getName());

    private final ProductoDAO productoDAO;
    private final ProductoPersonalizacionDAO personalizacionDAO;
    private final ComboDAO comboDAO;
    private final ConexionSupplier conexionSupplier;

    public MozoOrdenService() {
        this(new ProductoDAOImpl(), new ProductoPersonalizacionDAOImpl(),
                new ComboDAOImpl(), ConexionBD::getConnection);
    }

    public MozoOrdenService(ProductoDAO productoDAO,
                            ProductoPersonalizacionDAO personalizacionDAO,
                            ComboDAO comboDAO,
                            ConexionSupplier conexionSupplier) {
        this.productoDAO = productoDAO != null ? productoDAO : new ProductoDAOImpl();
        this.personalizacionDAO = personalizacionDAO != null ? personalizacionDAO : new ProductoPersonalizacionDAOImpl();
        this.comboDAO = comboDAO != null ? comboDAO : new ComboDAOImpl();
        this.conexionSupplier = conexionSupplier != null ? conexionSupplier : ConexionBD::getConnection;
    }

    /**
     * Lista los productos disponibles con sus opciones de personalización.
     * Ante cualquier fallo de conexión o consulta devuelve una lista vacía
     * para que la vista pueda aplicar su catálogo de respaldo.
     */
    public List<Producto> listarProductosDisponiblesConOpciones() {
        try (Connection conn = conexionSupplier.get()) {
            if (conn == null) {
                return List.of();
            }
            return CatalogoPersonalizadoHelper.listarProductosDisponiblesConOpciones(
                    conn, productoDAO, personalizacionDAO, comboDAO);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "No se pudieron listar los productos disponibles para la comanda", ex);
            return List.of();
        }
    }
}
