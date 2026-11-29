package com.foodcore.service;

import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.CuentaPorPagarDAO;
import com.foodcore.dao.impl.CajaDAOImpl;
import com.foodcore.dao.impl.CuentaPorPagarDAOImpl;
import com.foodcore.model.Caja;
import com.foodcore.model.CuentaPorPagar;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

public class CuentasPorPagarService {

    private static final Logger LOGGER = Logger.getLogger(CuentasPorPagarService.class.getName());

    private final CuentaPorPagarDAO cuentaPorPagarDAO;
    private final CajaDAO cajaDAO;
    private final JdbcTransactionManager.ConnectionSupplier connectionSupplier;

    public CuentasPorPagarService() {
        this(new CuentaPorPagarDAOImpl(), new CajaDAOImpl(), ConexionBD::getConnection);
    }

    public CuentasPorPagarService(CuentaPorPagarDAO cuentaPorPagarDAO, CajaDAO cajaDAO) {
        this(cuentaPorPagarDAO, cajaDAO, ConexionBD::getConnection);
    }

    public CuentasPorPagarService(CuentaPorPagarDAO cuentaPorPagarDAO,
                                  CajaDAO cajaDAO,
                                  JdbcTransactionManager.ConnectionSupplier connectionSupplier) {
        this.cuentaPorPagarDAO = Objects.requireNonNull(cuentaPorPagarDAO, "cuentaPorPagarDAO requerido");
        this.cajaDAO = Objects.requireNonNull(cajaDAO, "cajaDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "connectionSupplier requerido");
    }

    public List<CuentaPorPagar> listarPorFiltro(String filtro) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return filtro == null || "TODAS".equals(filtro)
                    ? cuentaPorPagarDAO.listarTodas(conn)
                    : cuentaPorPagarDAO.listarPorEstado(conn, filtro);
        }
    }

    public Integer obtenerIdCajaAbiertaOptional() {
        try (Connection conn = connectionSupplier.getConnection()) {
            Optional<Caja> caja = cajaDAO.obtenerCajaAbierta(conn);
            return caja.map(Caja::getIdCaja).orElse(null);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error consultando caja abierta para cuentas por pagar", ex);
            throw new IllegalStateException(
                    "Error consultando caja abierta para cuentas por pagar: " + ex.getMessage(), ex);
        }
    }
}
