package com.foodcore.service;

import com.foodcore.dao.CategoriaDAO;
import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.RecetaDAO;
import com.foodcore.exception.InsumoNoEncontradoException;
import com.foodcore.exception.NegocioException;
import com.foodcore.exception.StockInsuficienteException;
import com.foodcore.model.Categoria;
import com.foodcore.model.Insumo;
import com.foodcore.model.KardexMovimiento;
import com.foodcore.model.Producto;
import com.foodcore.model.Receta;
import com.foodcore.tx.TransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias puras para {@link MantenimientoService} (PR-46 / F-TEST-032).
 */
class MantenimientoServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                MantenimientoServiceUnitTest.class.getClassLoader(),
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
    @DisplayName("Ejecuta CRUD de categorías, productos, insumos y recetas validando reglas")
    void debeEjecutarCrudCatalogoInsumosYRecetas() throws Exception {
        AtomicInteger llamadasDao = new AtomicInteger();

        CategoriaDAO catDao = (CategoriaDAO) Proxy.newProxyInstance(
                CategoriaDAO.class.getClassLoader(),
                new Class<?>[]{CategoriaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodas" -> List.of(new Categoria(1, "Fondos", "", true));
                    case "crear" -> {
                        llamadasDao.incrementAndGet();
                        yield 1;
                    }
                    case "actualizar" -> {
                        llamadasDao.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });

        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> List.of(new Producto());
                    case "crear" -> {
                        llamadasDao.incrementAndGet();
                        yield 2;
                    }
                    case "actualizar", "cambiarDisponibilidad", "eliminar" -> {
                        llamadasDao.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });

        InsumoDAO insDao = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> List.of(new Insumo());
                    case "crear" -> {
                        llamadasDao.incrementAndGet();
                        yield 3L;
                    }
                    case "actualizar" -> {
                        llamadasDao.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });

        RecetaDAO recDao = (RecetaDAO) Proxy.newProxyInstance(
                RecetaDAO.class.getClassLoader(),
                new Class<?>[]{RecetaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarPorProducto" -> List.of(new Receta());
                    case "asociarInsumo", "eliminarComponente" -> {
                        llamadasDao.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });

        MantenimientoService service = new MantenimientoService(
                directTxManager(), catDao, prodDao, insDao, recDao, MantenimientoServiceUnitTest::dummyConnection);

        assertEquals(1, service.listarCategorias().size());
        service.guardarCategoria(new Categoria(0, "Entradas", "", true));
        service.guardarCategoria(new Categoria(1, "Fondos", "", true));

        assertEquals(1, service.listarProductos().size());
        Producto nuevoProd = new Producto(0, 1, "HAM-01", "Burger", "",
                new BigDecimal("20.00"), new BigDecimal("8.00"), true);
        service.guardarProducto(nuevoProd);
        nuevoProd.setIdProducto(2);
        service.guardarProducto(nuevoProd);
        service.alternarDisponibilidadProducto(2, false);
        service.eliminarProducto(2);

        assertEquals(1, service.listarInsumos().size());
        Insumo nuevoIns = new Insumo(0L, "INS-1", "Pan", "UND", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE);
        service.guardarInsumo(nuevoIns);
        nuevoIns.setIdInsumo(3L);
        service.guardarInsumo(nuevoIns);

        assertEquals(1, service.listarRecetaPorProducto(2).size());
        service.asociarInsumoAReceta(2, 3L, new BigDecimal("2.00"));
        service.eliminarInsumoDeReceta(9);

        assertEquals(10, llamadasDao.get());
        assertThrows(NegocioException.class, () -> service.guardarCategoria(new Categoria(0, "  ", "", true)));
        assertThrows(NegocioException.class, () -> service.guardarProducto(new Producto()));
        assertThrows(NegocioException.class, () -> service.guardarInsumo(new Insumo()));
        assertThrows(NegocioException.class, () -> service.asociarInsumoAReceta(2, 3L, BigDecimal.ZERO));
    }

    @Test
    @DisplayName("Registra ajustes de stock y movimientos Kárdex firmados validando stock e invariantes")
    void debeRegistrarAjusteStockYMovimientosKardex() throws Exception {
        Map<Long, BigDecimal> stocks = new HashMap<>();
        stocks.put(10L, new BigDecimal("10.0000"));

        InsumoDAO insDao = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "lockearPorIds" -> {
                        @SuppressWarnings("unchecked")
                        List<Long> ids = (List<Long>) args[1];
                        long id = ids.get(0);
                        Map<Long, BigDecimal> res = new HashMap<>();
                        if (stocks.containsKey(id)) {
                            res.put(id, stocks.get(id));
                        }
                        yield res;
                    }
                    case "actualizarStock" -> {
                        stocks.put((Long) args[1], (BigDecimal) args[2]);
                        yield null;
                    }
                    case "obtenerPorId" -> new Insumo(10L, "INS-10", "Queso", "KG",
                            stocks.get(10L), BigDecimal.ONE, new BigDecimal("18.00"));
                    case "insertarKardex" -> 55L;
                    default -> null;
                });

        MantenimientoService service = new MantenimientoService(
                directTxManager(), null, null, insDao, null, MantenimientoServiceUnitTest::dummyConnection);

        service.registrarAjusteStock(10L, new BigDecimal("15.0000"), "Conteo inicial");
        assertEquals(new BigDecimal("15.0000"), stocks.get(10L));

        KardexMovimiento entrada = service.registrarMovimientoKardex(
                10L, "ENTRADA", new BigDecimal("5.0000"), 3L, "Compra");
        assertEquals(new BigDecimal("5.0000"), entrada.getCantidad());
        assertEquals(new BigDecimal("20.0000"), entrada.getSaldoPosterior());

        KardexMovimiento merma = service.registrarMovimientoKardex(
                10L, "MERMA", new BigDecimal("2.5000"), 3L, "Vencimiento");
        assertEquals(new BigDecimal("-2.5000"), merma.getCantidad());
        assertEquals(new BigDecimal("17.5000"), merma.getSaldoPosterior());

        assertThrows(StockInsuficienteException.class, () -> service.registrarMovimientoKardex(
                10L, "SALIDA", new BigDecimal("99.0000"), 3L, "Exceso"));
        assertThrows(InsumoNoEncontradoException.class, () -> service.registrarAjusteStock(
                999L, BigDecimal.TEN, "No existe"));
        assertThrows(NegocioException.class, () -> service.registrarAjusteStock(
                10L, new BigDecimal("-1"), "Negativo"));
        assertThrows(NegocioException.class, () -> service.registrarAjusteStock(
                10L, BigDecimal.TEN, " "));
        assertThrows(NegocioException.class, () -> service.registrarMovimientoKardex(
                10L, "DESCONOCIDO", BigDecimal.ONE, 3L, "Inválido"));
        assertThrows(NegocioException.class, () -> service.registrarMovimientoKardex(
                10L, "AJUSTE", BigDecimal.ONE, 3L, ""));
    }
}
