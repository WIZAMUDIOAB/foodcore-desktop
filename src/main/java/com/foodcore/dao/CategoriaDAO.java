package com.foodcore.dao;

import com.foodcore.model.Categoria;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface CategoriaDAO {
    List<Categoria> listarTodas(Connection conn) throws SQLException;
    int crear(Connection conn, Categoria c) throws SQLException;
    void actualizar(Connection conn, Categoria c) throws SQLException;
    void eliminar(Connection conn, int idCategoria) throws SQLException;
    Optional<Integer> buscarIdPorNombreIgnoreCase(Connection conn, String nombre) throws SQLException;
    List<String> listarNombresActivos(Connection conn) throws SQLException;
}
