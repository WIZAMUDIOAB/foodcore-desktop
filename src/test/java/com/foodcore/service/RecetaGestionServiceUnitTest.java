package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.RecetaDAO;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.model.Receta;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias puras para {@link RecetaGestionService} (PR-46 / F-TEST-036).
 */
class RecetaGestionServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                RecetaGestionServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Lista catálogos de receta, consulta por producto, asocia insumo y elimina componente")
    void debeGestionarRecetasYCatalogos() throws Exception {
        AtomicInteger mutaciones = new AtomicInteger();

        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> List.of(new Producto()));
        InsumoDAO insDao = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> List.of(new Insumo()));
        RecetaDAO recDao = (RecetaDAO) Proxy.newProxyInstance(
                RecetaDAO.class.getClassLoader(),
                new Class<?>[]{RecetaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarPorProducto" -> List.of(new Receta());
                    case "asociarInsumo", "eliminarComponente" -> {
                        mutaciones.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });

        RecetaGestionService service = new RecetaGestionService(
                prodDao, insDao, recDao, RecetaGestionServiceUnitTest::dummyConnection);

        RecetaGestionService.CatalogoRecetaData data = service.listarCatalogosReceta();
        assertEquals(1, data.productos().size());
        assertEquals(1, data.insumos().size());
        assertEquals(1, service.listarPorProducto(5).size());

        service.asociarInsumo(5, 11L, new BigDecimal("0.2500"));
        service.eliminarComponente(3);
        assertEquals(2, mutaciones.get());

        RecetaGestionService.CatalogoRecetaData vacio = new RecetaGestionService.CatalogoRecetaData(null, null);
        assertEquals(0, vacio.productos().size());
        assertEquals(0, vacio.insumos().size());
    }

    @Test
    @DisplayName("Propaga SQLException en fallos de DAO")
    void debePropagarSqlException() {
        RecetaDAO failDao = (RecetaDAO) Proxy.newProxyInstance(
                RecetaDAO.class.getClassLoader(),
                new Class<?>[]{RecetaDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("Error receta");
                });
        RecetaGestionService service = new RecetaGestionService(
                null, null, failDao, RecetaGestionServiceUnitTest::dummyConnection);
        assertThrows(SQLException.class, () -> service.listarPorProducto(1));
    }
}
