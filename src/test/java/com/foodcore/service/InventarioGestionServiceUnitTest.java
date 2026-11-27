package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Insumo;
import com.foodcore.model.KardexMovimiento;
import com.foodcore.model.Usuario;
import com.foodcore.security.SesionManager;
import com.foodcore.tx.TransactionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link InventarioGestionService} (PR-45 / F-TEST-029).
 */
class InventarioGestionServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                InventarioGestionServiceUnitTest.class.getClassLoader(),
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

    @BeforeEach
    void setUp() {
        Usuario usr = new Usuario();
        usr.setIdUsuario(7);
        usr.setUsername("almacen1");
        SesionManager.iniciarSesion(null, usr, false);
    }

    @AfterEach
    void tearDown() {
        SesionManager.cerrarSesion();
    }

    @Test
    @DisplayName("Crea insumo con stock inicial (>0), registra compra y elimina insumo")
    void debeCrearInsumoConStockInicialRegistrarCompraYEliminar() throws Exception {
        AtomicReference<Insumo> creado = new AtomicReference<>();
        AtomicBoolean registroCompraInicial = new AtomicBoolean(false);
        AtomicLong eliminadoId = new AtomicLong();

        KardexMovimiento movCompra = new KardexMovimiento(1L, 15L, "COMPRA",
                new BigDecimal("10.0000"), BigDecimal.ZERO, new BigDecimal("10.0000"),
                new BigDecimal("12.50"), "COMPRA", null, 7L, "Ingreso", LocalDateTime.of(2026, 11, 18, 10, 0));

        InsumoDAO insumoDAO = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> List.of(creado.get());
                    case "crear" -> {
                        Insumo i = (Insumo) args[1];
                        i.setIdInsumo(15L);
                        creado.set(i);
                        yield 15L;
                    }
                    case "registrarCompraInsumo" -> {
                        registroCompraInicial.set(true);
                        yield movCompra;
                    }
                    case "obtenerPorId" -> creado.get();
                    case "eliminar" -> {
                        eliminadoId.set((Long) args[1]);
                        yield null;
                    }
                    default -> null;
                });

        InventarioGestionService service = new InventarioGestionService(
                insumoDAO, directTxManager(), InventarioGestionServiceUnitTest::dummyConnection);

        Insumo resultado = service.crearNuevoInsumoTransaccional(
                "  INS-HAR  ", " Harina ", "kg",
                new BigDecimal("5.00"), new BigDecimal("1.00"), new BigDecimal("4.20"));
        assertNotNull(resultado);
        assertEquals("INS-HAR", resultado.getCodigo());
        assertEquals("Harina", resultado.getNombre());
        assertTrue(registroCompraInicial.get());
        assertEquals(1, service.listarTodosInsumos().size());

        KardexMovimiento compra = service.registrarCompraTransaccional(
                15L, new BigDecimal("10.00"), new BigDecimal("12.50"), "Factura F001");
        assertEquals(15L, compra.getIdInsumo());

        service.eliminarInsumo(15L);
        assertEquals(15L, eliminadoId.get());
    }

    @Test
    @DisplayName("Sin stock inicial omite compra inicial y sin sesión falla ActorContext")
    void debeOmitirCompraInicialSinStockYExigirSesion() throws Exception {
        AtomicBoolean registroCompra = new AtomicBoolean(false);
        InsumoDAO insumoDAO = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "crear" -> 20L;
                    case "registrarCompraInsumo" -> {
                        registroCompra.set(true);
                        yield null;
                    }
                    case "obtenerPorId" -> new Insumo(20L, "INS-X", "Sal", "KG",
                            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE);
                    default -> null;
                });

        InventarioGestionService service = new InventarioGestionService(
                insumoDAO, directTxManager(), InventarioGestionServiceUnitTest::dummyConnection);

        Insumo res = service.crearNuevoInsumoTransaccional(
                null, "Sal", "kg", BigDecimal.ZERO, null, null);
        assertEquals(20L, res.getIdInsumo());
        assertFalse(registroCompra.get());

        SesionManager.cerrarSesion();
        assertThrows(IllegalStateException.class, () -> service.registrarCompraTransaccional(
                20L, BigDecimal.ONE, BigDecimal.ONE, "Sin actor"));
    }
}
