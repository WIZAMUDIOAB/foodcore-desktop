package com.foodcore.dao;

import com.foodcore.model.Categoria;
import com.foodcore.model.Producto;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface ProductoDAO {
    List<Categoria> listarCategorias(Connection conn) throws SQLException;
    List<Producto> listarProductosDisponibles(Connection conn) throws SQLException;
    List<Producto> listarMenuDelDia(Connection conn) throws SQLException;
    List<Producto> listarTodos(Connection conn) throws SQLException;
    List<Producto> listarPorCategoria(Connection conn, int idCategoria) throws SQLException;
    Producto buscarPorCodigo(Connection conn, String codigo) throws SQLException;
    Optional<String> obtenerImagenUrlPorId(Connection conn, int idProducto) throws SQLException;
    int crear(Connection conn, Producto p) throws SQLException;
    void actualizar(Connection conn, Producto p) throws SQLException;
    void reactivar(Connection conn, int idProducto) throws SQLException;
    void cambiarDisponibilidad(Connection conn, int idProducto, boolean disponible) throws SQLException;
    void cambiarMenuDelDia(Connection conn, int idProducto, boolean esMenuDelDia) throws SQLException;
    void eliminar(Connection conn, int idProducto) throws SQLException;
    Optional<Producto> buscarPorId(Connection conn, int idProducto) throws SQLException;
    void actualizarPrecioVenta(Connection conn, int idProducto, BigDecimal precioVenta) throws SQLException;
    boolean actualizarPlatilloOnboarding(Connection conn, int idProducto, int idCategoria,
                                         String nombre, BigDecimal precioVenta, BigDecimal costoEstimado)
            throws SQLException;
    int insertarPlatilloOnboarding(Connection conn, int idCategoria, String codigo, String nombre,
                                   String descripcion, BigDecimal precioVenta, BigDecimal costoEstimado)
            throws SQLException;
}
