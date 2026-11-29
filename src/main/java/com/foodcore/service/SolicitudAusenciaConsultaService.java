package com.foodcore.service;

import com.foodcore.dao.SolicitudAusenciaDAO;
import com.foodcore.dao.impl.SolicitudAusenciaDAOImpl;
import com.foodcore.model.SolicitudAusencia;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public class SolicitudAusenciaConsultaService {

    /**
     * Proveedor de conexión JDBC para desacoplar pruebas unitarias del pool global.
     */
    @FunctionalInterface
    public interface ConexionSupplier {
        Connection get() throws SQLException;
    }

    private final SolicitudAusenciaDAO solicitudDAO;
    private final ConexionSupplier conexionSupplier;

    public SolicitudAusenciaConsultaService() {
        this(new SolicitudAusenciaDAOImpl(), ConexionBD::getConnection);
    }

    public SolicitudAusenciaConsultaService(SolicitudAusenciaDAO solicitudDAO,
                                            ConexionSupplier conexionSupplier) {
        this.solicitudDAO = solicitudDAO != null ? solicitudDAO : new SolicitudAusenciaDAOImpl();
        this.conexionSupplier = conexionSupplier != null ? conexionSupplier : ConexionBD::getConnection;
    }

    public List<SolicitudAusencia> listarSolicitudes(boolean esGerente, int idUsuario) throws SQLException {
        try (Connection conn = conexionSupplier.get()) {
            return esGerente ? solicitudDAO.listarTodas(conn) : solicitudDAO.listarPorUsuario(conn, idUsuario);
        }
    }
}