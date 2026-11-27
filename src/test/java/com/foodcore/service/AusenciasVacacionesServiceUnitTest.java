package com.foodcore.service;

import com.foodcore.dao.ExpedienteUsuarioDAO;
import com.foodcore.dao.SolicitudAusenciaDAO;
import com.foodcore.dao.VacacionesDAO;
import com.foodcore.model.SolicitudAusencia;
import com.foodcore.model.Vacaciones;
import com.foodcore.service.impl.AusenciasVacacionesServiceImpl;
import com.foodcore.tx.impl.JdbcTransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de transaccionalidad ACID y precisión {@code BigDecimal} para {@link AusenciasVacacionesServiceImpl}.
 */
class AusenciasVacacionesServiceUnitTest {

    @Test
    @DisplayName("aprobarSolicitud revierte transacción en TransactionManager si saldo disponible es insuficiente")
    void aprobarSolicitudRevierteTransaccionSiSaldoInsuficiente() {
        ConnectionTracker connTracker = crearConexionMock();
        JdbcTransactionManager tx = new JdbcTransactionManager(() -> connTracker.proxy);

        SolicitudAusencia sol = new SolicitudAusencia(
                10, 4, "VACACIONES",
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 5),
                "Viaje familiar", "PENDIENTE"
        );
        sol.setDiasSolicitados(5);

        Vacaciones saldo = new Vacaciones();
        saldo.setIdUsuario(4);
        saldo.setPeriodoAnio(2026);
        saldo.setDiasAsignados(15);
        saldo.setDiasGozados(12);

        AtomicInteger llamadasDescuento = new AtomicInteger();
        AusenciasVacacionesServiceImpl service = crearServicioStub(tx, sol, saldo, false, llamadasDescuento);

        assertThrows(IllegalStateException.class,
                () -> service.aprobarSolicitud(10, "Aprobado", 1));

        assertEquals(1, llamadasDescuento.get());
        assertEquals(0, connTracker.commits.get());
        assertEquals(1, connTracker.rollbacks.get());
        assertEquals(List.of(false, true), connTracker.autoCommitHistory);
        assertTrue(connTracker.closed.get());
    }

    @Test
    @DisplayName("aprobarSolicitud confirma transacción en TransactionManager cuando el descuento tiene éxito")
    void aprobarSolicitudConfirmaTransaccionCuandoHaySaldo() {
        ConnectionTracker connTracker = crearConexionMock();
        JdbcTransactionManager tx = new JdbcTransactionManager(() -> connTracker.proxy);

        SolicitudAusencia sol = new SolicitudAusencia(
                11, 4, "VACACIONES",
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 2),
                "Descanso", "PENDIENTE"
        );
        sol.setDiasSolicitados(2);

        Vacaciones saldo = new Vacaciones();
        saldo.setIdUsuario(4);
        saldo.setPeriodoAnio(2026);
        saldo.setDiasAsignados(15);
        saldo.setDiasGozados(0);

        AtomicInteger llamadasDescuento = new AtomicInteger();
        AusenciasVacacionesServiceImpl service = crearServicioStub(tx, sol, saldo, true, llamadasDescuento);

        service.aprobarSolicitud(11, "Aprobado", 1);

        assertEquals(1, llamadasDescuento.get());
        assertEquals(1, connTracker.commits.get());
        assertEquals(0, connTracker.rollbacks.get());
        assertEquals(List.of(false, true), connTracker.autoCommitHistory);
    }

    @Test
    @DisplayName("calcularDiasAsignadosPorAntiguedad usa multiplicación BigDecimal exacta para 0, 6, 7, 12 y 24 meses")
    void calcularDiasAsignadosPorAntiguedadExacto() {
        LocalDate ref = LocalDate.of(2026, 11, 26);
        assertEquals(15, AusenciasVacacionesServiceImpl.calcularDiasAsignadosPorAntiguedad(ref, ref));
        assertEquals(15, AusenciasVacacionesServiceImpl.calcularDiasAsignadosPorAntiguedad(ref.minusMonths(6), ref));
        assertEquals(17, AusenciasVacacionesServiceImpl.calcularDiasAsignadosPorAntiguedad(ref.minusMonths(7), ref));
        assertEquals(30, AusenciasVacacionesServiceImpl.calcularDiasAsignadosPorAntiguedad(ref.minusMonths(12), ref));
        assertEquals(30, AusenciasVacacionesServiceImpl.calcularDiasAsignadosPorAntiguedad(ref.minusMonths(24), ref));
    }

    @Test
    @DisplayName("AusenciasVacacionesServiceImpl no gestiona setAutoCommit manualmente")
    void servicioNoContieneSetAutoCommitManual() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/foodcore/service/impl/AusenciasVacacionesServiceImpl.java"));
        assertFalse(source.contains("setAutoCommit"),
                "AusenciasVacacionesServiceImpl debe delegar la transacción al TransactionManager");
    }

    private static AusenciasVacacionesServiceImpl crearServicioStub(
            JdbcTransactionManager tx,
            SolicitudAusencia solicitud,
            Vacaciones saldo,
            boolean descuentoExitoso,
            AtomicInteger llamadasDescuento) {
        SolicitudAusenciaDAO solicitudDao = (SolicitudAusenciaDAO) Proxy.newProxyInstance(
                SolicitudAusenciaDAO.class.getClassLoader(),
                new Class<?>[]{SolicitudAusenciaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "buscarPorId" -> Optional.of(solicitud);
                    case "actualizarEstadoSiPendiente" -> true;
                    default -> valorPorDefecto(method.getReturnType());
                });
        VacacionesDAO vacacionesDao = (VacacionesDAO) Proxy.newProxyInstance(
                VacacionesDAO.class.getClassLoader(),
                new Class<?>[]{VacacionesDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "buscarPorUsuarioYAnio" -> Optional.of(saldo);
                    case "incrementarDiasGozadosSiDisponible" -> {
                        llamadasDescuento.incrementAndGet();
                        yield descuentoExitoso;
                    }
                    default -> valorPorDefecto(method.getReturnType());
                });
        ExpedienteUsuarioDAO expedienteDao = (ExpedienteUsuarioDAO) Proxy.newProxyInstance(
                ExpedienteUsuarioDAO.class.getClassLoader(),
                new Class<?>[]{ExpedienteUsuarioDAO.class},
                (proxy, method, args) -> valorPorDefecto(method.getReturnType()));
        return new AusenciasVacacionesServiceImpl(tx, solicitudDao, vacacionesDao, expedienteDao);
    }

    private static ConnectionTracker crearConexionMock() {
        ConnectionTracker tracker = new ConnectionTracker();
        tracker.proxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> tracker.autoCommit;
                    case "setAutoCommit" -> {
                        boolean val = (Boolean) args[0];
                        tracker.autoCommit = val;
                        tracker.autoCommitHistory.add(val);
                        yield null;
                    }
                    case "commit" -> {
                        tracker.commits.incrementAndGet();
                        yield null;
                    }
                    case "rollback" -> {
                        tracker.rollbacks.incrementAndGet();
                        yield null;
                    }
                    case "close" -> {
                        tracker.closed.set(true);
                        yield null;
                    }
                    case "isClosed" -> tracker.closed.get();
                    default -> valorPorDefecto(method.getReturnType());
                });
        return tracker;
    }

    private static Object valorPorDefecto(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == Optional.class) {
            return Optional.empty();
        }
        if (returnType == List.class) {
            return List.of();
        }
        return null;
    }

    private static final class ConnectionTracker {
        private final AtomicInteger commits = new AtomicInteger();
        private final AtomicInteger rollbacks = new AtomicInteger();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final List<Boolean> autoCommitHistory = new ArrayList<>();
        private boolean autoCommit = true;
        private Connection proxy;
    }
}
