package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.CierreContableDAO;
import com.foodcore.dao.InsumoDAO;
import com.foodcore.exception.InsumoNoEncontradoException;
import com.foodcore.exception.NegocioException;
import com.foodcore.exception.PeriodoCerradoException;
import com.foodcore.model.Insumo;
import com.foodcore.model.ItemInventarioFisico;
import com.foodcore.model.KardexMovimiento;
import com.foodcore.tx.TransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link InventarioFisicoService} (PR-45 / F-TEST-038).
 */
class InventarioFisicoServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                InventarioFisicoServiceUnitTest.class.getClassLoader(),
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
    @DisplayName("Lista insumos para conteo y aplica ajustes físicos (+/-) omitiendo diferencias cero")
    void debeListarInsumosYAplicarAjustesInventarioFisico() throws Exception {
        Insumo carne = new Insumo(1L, "INS-1", "Carne", "KG",
                new BigDecimal("10.0000"), new BigDecimal("2.0000"), new BigDecimal("30.00"));
        Insumo queso = new Insumo(2L, "INS-2", "Queso", "KG",
                new BigDecimal("5.0000"), new BigDecimal("1.0000"), new BigDecimal("20.00"));
        Insumo sal = new Insumo(3L, "INS-3", "Sal", "KG",
                new BigDecimal("3.0000"), new BigDecimal("0.5000"), new BigDecimal("2.00"));

        List<KardexMovimiento> kardexRegistrados = new ArrayList<>();
        AtomicBoolean audito = new AtomicBoolean(false);

        InsumoDAO insumoDAO = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> List.of(carne, queso, sal);
                    case "lockearPorIds" -> new HashMap<>(Map.of(
                            1L, new BigDecimal("10.0000"),
                            2L, new BigDecimal("5.0000"),
                            3L, new BigDecimal("3.0000")));
                    case "obtenerPorId" -> ((Long) args[1]) == 1L ? carne : queso;
                    case "insertarKardex" -> {
                        kardexRegistrados.add((KardexMovimiento) args[1]);
                        yield (long) kardexRegistrados.size();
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

        CierreContableDAO cierreDAO = (CierreContableDAO) Proxy.newProxyInstance(
                CierreContableDAO.class.getClassLoader(),
                new Class<?>[]{CierreContableDAO.class},
                (proxy, method, args) -> false);
        CierreContableService cierreService = new CierreContableService(
                directTxManager(), cierreDAO, auditoriaDAO, InventarioFisicoServiceUnitTest::dummyConnection);

        InventarioFisicoService service = new InventarioFisicoService(
                directTxManager(), insumoDAO, auditoriaDAO, cierreService,
                InventarioFisicoServiceUnitTest::dummyConnection);

        List<ItemInventarioFisico> conteos = service.listarInsumosParaConteo();
        assertEquals(3, conteos.size());

        conteos.get(0).setStockContado(new BigDecimal("12.0000")); // +2.0000 sobrante
        conteos.get(0).setObservacion("Caja extra hallada");
        conteos.get(1).setStockContado(new BigDecimal("4.2500"));  // -0.7500 faltante
        // conteos.get(2) queda igual en 3.0000 -> diferencia 0, debe omitirse

        InventarioFisicoService.ResultadoAjusteInventarioFisico res =
                service.aplicarAjustesInventarioFisico(conteos, 9, "Cierre semanal");

        assertEquals(3, res.totalEvaluados());
        assertEquals(2, res.insumosAjustados());
        assertEquals(new BigDecimal("1.2500"), res.sumaDiferenciaNeta());
        assertEquals(2, kardexRegistrados.size());
        assertTrue(audito.get());
    }

    @Test
    @DisplayName("Rechaza conteos vacíos, negativos, inexistentes o en período cerrado")
    void debeValidarEntradasPeriodoYExistenciaInsumo() {
        InsumoDAO insumoDAO = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "lockearPorIds" -> Map.of();
                    default -> null;
                });
        AuditoriaDAO auditoriaDAO = (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (proxy, method, args) -> null);

        AtomicBoolean cerrado = new AtomicBoolean(false);
        CierreContableDAO cierreDAO = (CierreContableDAO) Proxy.newProxyInstance(
                CierreContableDAO.class.getClassLoader(),
                new Class<?>[]{CierreContableDAO.class},
                (proxy, method, args) -> cerrado.get());
        CierreContableService cierreService = new CierreContableService(
                directTxManager(), cierreDAO, auditoriaDAO, InventarioFisicoServiceUnitTest::dummyConnection);

        InventarioFisicoService service = new InventarioFisicoService(
                directTxManager(), insumoDAO, auditoriaDAO, cierreService,
                InventarioFisicoServiceUnitTest::dummyConnection);

        assertThrows(NegocioException.class,
                () -> service.aplicarAjustesInventarioFisico(List.of(), 9, "Vacío"));

        ItemInventarioFisico negativo = new ItemInventarioFisico(
                1L, "INS-1", "Carne", "KG", BigDecimal.TEN, new BigDecimal("-1"), BigDecimal.ONE);
        assertThrows(NegocioException.class,
                () -> service.aplicarAjustesInventarioFisico(List.of(negativo), 9, "Negativo"));

        ItemInventarioFisico inexistente = new ItemInventarioFisico(
                99L, "INS-99", "Fantasma", "KG", BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.ONE);
        assertThrows(InsumoNoEncontradoException.class,
                () -> service.aplicarAjustesInventarioFisico(List.of(inexistente), 9, "No existe"));

        cerrado.set(true);
        assertThrows(PeriodoCerradoException.class,
                () -> service.aplicarAjustesInventarioFisico(List.of(inexistente), 9, "Mes cerrado"));
    }
}
