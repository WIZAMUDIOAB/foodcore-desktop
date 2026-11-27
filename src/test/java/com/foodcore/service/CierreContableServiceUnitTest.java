package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.CierreContableDAO;
import com.foodcore.exception.NegocioException;
import com.foodcore.exception.PeriodoCerradoException;
import com.foodcore.model.CierreContable;
import com.foodcore.tx.TransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link CierreContableService} (PR-45 / F-TEST-038).
 */
class CierreContableServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                CierreContableServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    private static TransactionManager directTxManager() {
        return new TransactionManager() {
            @Override
            public <T> T execute(Function<Connection, T> work) {
                return work.apply(dummyConnection());
            }

            @Override
            public void executeVoid(Consumer<Connection> work) {
                work.accept(dummyConnection());
            }

            @Override
            public <T> T executeChecked(CheckedWork<T> work) throws NegocioException, SQLException {
                return work.apply(dummyConnection());
            }

            @Override
            public void executeVoidChecked(CheckedVoidWork work) throws NegocioException, SQLException {
                work.accept(dummyConnection());
            }
        };
    }

    @Test
    @DisplayName("Cierra período abierto registrando auditoría y rechaza período inválido o ya cerrado")
    void debeCerrarMesYRechazarPeriodoCerradoOInvalido() throws Exception {
        AtomicBoolean yaCerrado = new AtomicBoolean(false);
        AtomicBoolean audito = new AtomicBoolean(false);

        CierreContable cierre = new CierreContable();
        cierre.setAnio(2026);
        cierre.setMes(10);
        cierre.setEstado("CERRADO");

        CierreContableDAO cierreDAO = (CierreContableDAO) Proxy.newProxyInstance(
                CierreContableDAO.class.getClassLoader(),
                new Class<?>[]{CierreContableDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "estaPeriodoCerrado" -> yaCerrado.get();
                    case "obtenerPorPeriodo" -> yaCerrado.get() ? Optional.of(cierre) : Optional.empty();
                    case "listarTodos" -> List.of(cierre);
                    case "registrarCierre" -> {
                        yaCerrado.set(true);
                        yield args[1];
                    }
                    default -> null;
                });

        AuditoriaDAO auditoriaDAO = (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (proxy, method, args) -> {
                    if ("registrarEventoSeguro".equals(method.getName())) {
                        audito.set(true);
                    }
                    return null;
                });

        CierreContableService service = new CierreContableService(
                directTxManager(), cierreDAO, auditoriaDAO, CierreContableServiceUnitTest::dummyConnection);

        assertFalse(service.estaPeriodoCerrado(2026, 10));
        assertFalse(service.estaPeriodoCerrado((Connection) null, 2026, 10));
        assertFalse(service.estaPeriodoCerrado(dummyConnection(), 2026, 13));

        CierreContable guardado = service.cerrarMes(2026, 10, 5, "  Cierre octubre  ");
        assertEquals("CERRADO", guardado.getEstado());
        assertEquals("Cierre octubre", guardado.getObservaciones());
        assertTrue(audito.get());
        assertTrue(service.obtenerCierre(2026, 10).isPresent());
        assertEquals(1, service.listarCierres().size());

        assertThrows(PeriodoCerradoException.class, () -> service.cerrarMes(2026, 10, 5, "Repetido"));
        assertThrows(PeriodoCerradoException.class,
                () -> service.validarPeriodoAbierto(dummyConnection(), LocalDate.of(2026, 10, 15)));
        assertThrows(PeriodoCerradoException.class,
                () -> service.validarPeriodoAbierto(dummyConnection(), LocalDateTime.of(2026, 10, 15, 18, 0)));
        assertThrows(NegocioException.class, () -> service.cerrarMes(1999, 10, 5, ""));
        assertThrows(NegocioException.class, () -> service.cerrarMes(2026, 0, 5, ""));
    }
}
