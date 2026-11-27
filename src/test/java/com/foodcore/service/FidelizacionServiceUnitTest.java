package com.foodcore.service;

import com.foodcore.dao.ClienteDAO;
import com.foodcore.dao.FidelizacionDAO;
import com.foodcore.model.CuponCumpleanos;
import com.foodcore.model.FidelizacionMovimiento;
import com.foodcore.tx.impl.JdbcTransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de propagación explícita de errores y cálculo de puntos/canjes en {@link FidelizacionService}.
 */
class FidelizacionServiceUnitTest {

    @Test
    @DisplayName("buscarCuponPorCodigo, listarHistorialCliente y obtenerPuntosCliente retornan datos de DAO")
    void consultasFidelizacionHappyPath() {
        CuponCumpleanos cupon = new CuponCumpleanos(
                1, 5, "BDAY-2026-11-ABC", new BigDecimal("15.00"), 11, false,
                LocalDateTime.of(2026, 11, 1, 10, 0));
        FidelizacionMovimiento mov = new FidelizacionMovimiento(
                2, 5, 10, "ACUMULACION", 50, "Compra", LocalDateTime.of(2026, 11, 2, 12, 0));

        FidelizacionDAO fidDao = (FidelizacionDAO) Proxy.newProxyInstance(
                FidelizacionDAO.class.getClassLoader(),
                new Class<?>[]{FidelizacionDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "buscarCuponPorCodigo" -> Optional.of(cupon);
                    case "listarPorCliente" -> List.of(mov);
                    case "obtenerPuntosActuales" -> 240;
                    case "acreditarPuntosAtomico" -> true;
                    default -> valorPorDefecto(m.getReturnType());
                });
        ClienteDAO cliDao = (ClienteDAO) Proxy.newProxyInstance(
                ClienteDAO.class.getClassLoader(),
                new Class<?>[]{ClienteDAO.class},
                (p, m, a) -> Optional.empty());

        FidelizacionService svc = new FidelizacionService(
                fidDao, cliDao, new JdbcTransactionManager(() -> crearConexionMock()), () -> crearConexionMock());

        assertTrue(svc.buscarCuponPorCodigo("BDAY-2026-11-ABC").isPresent());
        assertEquals(1, svc.listarHistorialCliente(5).size());
        assertEquals(240, svc.obtenerPuntosCliente(5));
        assertEquals(50, svc.acumularPuntosPorVenta(5, 10, new BigDecimal("50.00")));
    }

    @Test
    @DisplayName("buscarCuponPorCodigo, listarHistorialCliente y obtenerPuntosCliente registran WARNING y fallan ante SQLException")
    void consultasFidelizacionPropaganYLogueanErrorSql() {
        FidelizacionDAO fidDaoError = (FidelizacionDAO) Proxy.newProxyInstance(
                FidelizacionDAO.class.getClassLoader(),
                new Class<?>[]{FidelizacionDAO.class},
                (p, m, a) -> {
                    throw new SQLException("Error de lectura fidelización", "08001", 2002);
                });
        ClienteDAO cliDao = (ClienteDAO) Proxy.newProxyInstance(
                ClienteDAO.class.getClassLoader(),
                new Class<?>[]{ClienteDAO.class},
                (p, m, a) -> Optional.empty());

        FidelizacionService svc = new FidelizacionService(
                fidDaoError, cliDao, new JdbcTransactionManager(() -> crearConexionMock()), () -> crearConexionMock());
        Logger logger = Logger.getLogger(FidelizacionService.class.getName());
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
            assertThrows(IllegalStateException.class, () -> svc.buscarCuponPorCodigo("X"));
            assertThrows(IllegalStateException.class, () -> svc.listarHistorialCliente(5));
            assertThrows(IllegalStateException.class, () -> svc.obtenerPuntosCliente(5));
            assertTrue(warnings.size() >= 3);
        } finally {
            logger.removeHandler(handler);
        }
    }

    private static Object valorPorDefecto(Class<?> returnType) {
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == boolean.class) {
            return false;
        }
        return null;
    }

    private static Connection crearConexionMock() {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);
    }
}
