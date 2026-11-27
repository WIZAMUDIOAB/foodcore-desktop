package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.impl.InsumoDAOImpl;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.dao.RecetaDAO;
import com.foodcore.dao.impl.RecetaDAOImpl;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.model.Receta;
import com.foodcore.util.ConexionBD;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * Servicio de negocio para la gestión de recetas y escandallos (§2.3):
 * catálogo de platillos e insumos, componentes por producto y asociación o
 * eliminación transaccional de insumos. Encapsula el acceso a
 * {@link ProductoDAO}, {@link InsumoDAO} y {@link RecetaDAO} junto con la
 * apertura y cierre de la conexión.
 */
public class RecetaGestionService {

    /**
     * Proveedor de conexión JDBC para desacoplar pruebas unitarias del pool global.
     */
    @FunctionalInterface
    public interface ConexionSupplier {
        Connection get() throws SQLException;
    }

    private final ProductoDAO productoDAO;
    private final InsumoDAO insumoDAO;
    private final RecetaDAO recetaDAO;
    private final ConexionSupplier conexionSupplier;

    public RecetaGestionService() {
        this(new ProductoDAOImpl(), new InsumoDAOImpl(), new RecetaDAOImpl(), ConexionBD::getConnection);
    }

    public RecetaGestionService(ProductoDAO productoDAO,
                                InsumoDAO insumoDAO,
                                RecetaDAO recetaDAO,
                                ConexionSupplier conexionSupplier) {
        this.productoDAO = productoDAO != null ? productoDAO : new ProductoDAOImpl();
        this.insumoDAO = insumoDAO != null ? insumoDAO : new InsumoDAOImpl();
        this.recetaDAO = recetaDAO != null ? recetaDAO : new RecetaDAOImpl();
        this.conexionSupplier = conexionSupplier != null ? conexionSupplier : ConexionBD::getConnection;
    }

    /**
     * Catálogo necesario para la pantalla de recetas: platillos e insumos.
     */
    public record CatalogoRecetaData(List<Producto> productos, List<Insumo> insumos) {
        public CatalogoRecetaData {
            productos = productos != null ? List.copyOf(productos) : List.of();
            insumos = insumos != null ? List.copyOf(insumos) : List.of();
        }
    }

    public CatalogoRecetaData listarCatalogosReceta() throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            List<Producto> productos = productoDAO.listarTodos(conn);
            List<Insumo> insumos = insumoDAO.listarTodos(conn);
            return new CatalogoRecetaData(productos, insumos);
        }
    }

    public List<Receta> listarPorProducto(int idProducto) throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            return recetaDAO.listarPorProducto(conn, idProducto);
        }
    }

    public void asociarInsumo(int idProducto, long idInsumo, BigDecimal cantidad) throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            recetaDAO.asociarInsumo(conn, idProducto, idInsumo, cantidad);
        }
    }

    public void eliminarComponente(int idReceta) throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            recetaDAO.eliminarComponente(conn, idReceta);
        }
    }
}
