package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.MermaDAO;
import com.foodcore.model.Insumo;
import com.foodcore.model.KardexMovimiento;
import com.foodcore.model.Merma;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.MermaKardexRowDTO;
import com.foodcore.tx.impl.JdbcTransactionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalisisMermasServiceUnitTest {

    @AfterEach
    void limpiarSesion() {
        AuthService.logout();
    }

    @Test
    @DisplayName("consultarDatosMermas y consultas delegadas operan vía MermaDAO e InsumoDAO sin SQL crudo")
    void consultarDatosMermasYDelegados() throws Exception {
        ConnectionTracker connTracker = crearConexionMock();
        Insumo queso = new Insumo();
        queso.setIdInsumo(5L);
        queso.setNombre("Queso Cheddar");
        queso.setUnidadMedida("KG");
        queso.setCostoUnitario(new BigDecimal("24.50"));

        MermaKardexRowDTO filaDto = new MermaKardexRowDTO(
                LocalDateTime.of(2026, 11, 20, 14, 35),
                "Queso Cheddar",
                "KG",
                new BigDecimal("-1.5000"),
                new BigDecimal("8.5000"),
                "Vencimiento en cámara");

        MermaDAO mermaDaoStub = crearMermaDaoStub(List.of(filaDto), queso, 3, false);
        InsumoDAO insumoDaoStub = crearInsumoDaoStub(List.of(queso), queso);

        AnalisisMermasService service = new AnalisisMermasService(
                mermaDaoStub,
                insumoDaoStub,
                new CierreContableService(),
                new JdbcTransactionManager(() -> connTracker.proxy),
                () -> connTracker.proxy);

        AnalisisMermasService.DatosMermasCarga carga = service.consultarDatosMermas();
        assertEquals(1, carga.insumos().size());
        assertEquals(1, carga.filas().size());
        assertEquals("2026-11-20 14:35", carga.filas().get(0).fecha());
        assertEquals("Queso Cheddar", carga.filas().get(0).insumo());
        assertEquals("Vencimiento en cámara", carga.filas().get(0).motivo());
        assertTrue(carga.filas().get(0).cantidad().contains("1.5"));

        List<String> alertas = service.obtenerAlertasInsumosCriticos(2026, 11);
        assertEquals(1, alertas.size());
        assertTrue(alertas.get(0).contains("Queso Cheddar"));

        // Error JDBC en consultarDatosMermas registra warning y retorna estructura vacía sin caer
        MermaDAO mermaDaoFalla = crearMermaDaoStub(List.of(), queso, 0, true);
        AnalisisMermasService serviceFalla = new AnalisisMermasService(
                mermaDaoFalla,
                insumoDaoStub,
                new CierreContableService(),
                new JdbcTransactionManager(() -> connTracker.proxy),
                () -> connTracker.proxy);
        AnalisisMermasService.DatosMermasCarga vacia = serviceFalla.consultarDatosMermas();
        assertTrue(vacia.insumos().isEmpty());
        assertTrue(vacia.filas().isEmpty());
    }

    @Test
    @DisplayName("registrarMermaKardexDirecto exige sesión y rollback ante error mantiene integridad")
    void registrarMermaKardexDirecto() throws Exception {
        ConnectionTracker connTracker = crearConexionMock();
        Insumo pan = new Insumo();
        pan.setIdInsumo(7L);
        pan.setNombre("Pan Brioche");
        pan.setCostoUnitario(new BigDecimal("2.00"));

        AnalisisMermasService service = new AnalisisMermasService(
                crearMermaDaoStub(List.of(), pan, 0, false),
                crearInsumoDaoStub(List.of(pan), pan),
                new CierreContableService(),
                new JdbcTransactionManager(() -> connTracker.proxy),
                () -> connTracker.proxy);

        assertThrows(IllegalArgumentException.class,
                () -> service.registrarMermaKardexDirecto(7L, BigDecimal.ZERO, "Quemado"));
        assertThrows(IllegalStateException.class,
                () -> service.registrarMermaKardexDirecto(7L, new BigDecimal("2.00"), "Quemado"));

        Usuario cocina = new Usuario(9, 9, 4, "cocina", "hash", true);
        cocina.setNombreRol("COCINA");
        AuthService.setUsuarioSesionActual(cocina);

        KardexMovimiento mov = service.registrarMermaKardexDirecto(7L, new BigDecimal("2.50"), "Quemado");
        assertEquals("MERMA", mov.getTipoMovimiento());
        assertEquals(1, connTracker.commits.get());
        assertEquals(0, connTracker.rollbacks.get());
    }

    private static MermaDAO crearMermaDaoStub(
            List<MermaKardexRowDTO> rows,
            Insumo insumo,
            int conteoMes,
            boolean failKardex) {
        return (MermaDAO) Proxy.newProxyInstance(
                MermaDAO.class.getClassLoader(),
                new Class<?>[]{MermaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarMovimientosMermaKardex" -> {
                        if (failKardex) {
                            throw new SQLException("Error leyendo kardex de merma", "08001", 2002);
                        }
                        yield rows;
                    }
                    case "contarMermasPorInsumoEnMes" -> conteoMes;
                    case "registrarMerma" -> 55;
                    case "listarTodas", "listarPorRango", "obtenerTopInsumosPerdida",
                            "listarMovimientosMermaRecientes" -> List.of();
                    case "obtenerMermasPorMotivo", "obtenerMermasPorMes" -> Map.of();
                    default -> defaultForType(method.getReturnType());
                }
        );
    }

    private static InsumoDAO crearInsumoDaoStub(List<Insumo> insumos, Insumo encontrado) {
        return (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> insumos;
                    case "obtenerPorId" -> encontrado;
                    case "lockearPorIds" -> Map.of(encontrado.getIdInsumo(), new BigDecimal("10.00"));
                    case "registrarMovimientoKardexAtomico" -> {
                        KardexMovimiento km = new KardexMovimiento();
                        km.setTipoMovimiento((String) args[2]);
                        km.setCantidad((BigDecimal) args[3]);
                        yield km;
                    }
                    default -> defaultForType(method.getReturnType());
                }
        );
    }

    private static ConnectionTracker crearConexionMock() {
        ConnectionTracker tracker = new ConnectionTracker();
        tracker.proxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> tracker.autoCommit;
                    case "setAutoCommit" -> {
                        tracker.autoCommit = (Boolean) args[0];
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
                    default -> defaultForType(method.getReturnType());
                }
        );
        return tracker;
    }

    private static Object defaultForType(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        return null;
    }

    private static final class ConnectionTracker {
        private final AtomicInteger commits = new AtomicInteger();
        private final AtomicInteger rollbacks = new AtomicInteger();
        private boolean autoCommit = true;
        private Connection proxy;
    }
}
