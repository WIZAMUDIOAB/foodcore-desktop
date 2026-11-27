package com.foodcore.service;

import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.CuentaPorPagarDAO;
import com.foodcore.model.Caja;
import com.foodcore.model.CuentaPorPagar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de manejo explícito de errores y consultas en {@link CuentasPorPagarService}.
 */
class CuentasPorPagarServiceUnitTest {

    @Test
    @DisplayName("listarPorFiltro y obtenerIdCajaAbiertaOptional resuelven datos reales desde DAO")
    void listarPorFiltroYObtenerCajaAbierta() throws Exception {
        Connection conn = crearConexionMock();
        CuentaPorPagar cxp = new CuentaPorPagar();
        cxp.setIdCuentaPagar(7);
        Caja caja = new Caja();
        caja.setIdCaja(12);

        CuentaPorPagarDAO cxpDao = (CuentaPorPagarDAO) Proxy.newProxyInstance(
                CuentaPorPagarDAO.class.getClassLoader(),
                new Class<?>[]{CuentaPorPagarDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "listarTodas" -> List.of(cxp);
                    case "listarPorEstado" -> List.of();
                    default -> null;
                });
        CajaDAO cajaDao = (CajaDAO) Proxy.newProxyInstance(
                CajaDAO.class.getClassLoader(),
                new Class<?>[]{CajaDAO.class},
                (p, m, a) -> "obtenerCajaAbierta".equals(m.getName()) ? Optional.of(caja) : Optional.empty());

        CuentasPorPagarService svc = new CuentasPorPagarService(cxpDao, cajaDao, () -> conn);
        assertEquals(1, svc.listarPorFiltro("TODAS").size());
        assertEquals(0, svc.listarPorFiltro("PENDIENTE").size());
        assertEquals(12, svc.obtenerIdCajaAbiertaOptional());

        CajaDAO sinCajaDao = (CajaDAO) Proxy.newProxyInstance(
                CajaDAO.class.getClassLoader(),
                new Class<?>[]{CajaDAO.class},
                (p, m, a) -> Optional.empty());
        CuentasPorPagarService svcSinCaja = new CuentasPorPagarService(cxpDao, sinCajaDao, () -> conn);
        assertNull(svcSinCaja.obtenerIdCajaAbiertaOptional());
    }

    @Test
    @DisplayName("obtenerIdCajaAbiertaOptional registra WARNING y propaga IllegalStateException ante SQLException")
    void obtenerIdCajaAbiertaPropagaYLogueaErrorSql() {
        CuentaPorPagarDAO cxpDao = (CuentaPorPagarDAO) Proxy.newProxyInstance(
                CuentaPorPagarDAO.class.getClassLoader(),
                new Class<?>[]{CuentaPorPagarDAO.class},
                (p, m, a) -> List.of());
        CajaDAO cajaDaoError = (CajaDAO) Proxy.newProxyInstance(
                CajaDAO.class.getClassLoader(),
                new Class<?>[]{CajaDAO.class},
                (p, m, a) -> {
                    throw new SQLException("Fallo leyendo caja abierta", "08001", 2002);
                });

        CuentasPorPagarService svc = new CuentasPorPagarService(cxpDao, cajaDaoError, () -> crearConexionMock());
        Logger logger = Logger.getLogger(CuentasPorPagarService.class.getName());
        List<LogRecord> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record != null && record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            IllegalStateException ex = assertThrows(IllegalStateException.class, svc::obtenerIdCajaAbiertaOptional);
            assertTrue(ex.getCause() instanceof SQLException);
            assertTrue(warnings.stream().anyMatch(r -> r.getMessage() != null
                    && r.getMessage().contains("Error consultando caja abierta")));
        } finally {
            logger.removeHandler(handler);
        }
    }

    private static Connection crearConexionMock() {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);
    }
}
