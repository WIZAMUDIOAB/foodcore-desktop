package com.foodcore.service;

import com.foodcore.dao.HistorialPrecioDAO;
import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.model.HistorialPrecio;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias puras para {@link HistorialPreciosService} (PR-45 / F-TEST-028).
 */
class HistorialPreciosServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                HistorialPreciosServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Lista historial de precios y catálogos consolidados de productos e insumos")
    void debeListarHistorialYCatalogosPrecios() throws Exception {
        HistorialPrecio hp = new HistorialPrecio();
        hp.setIdHistorial(9);
        hp.setMotivo("Ajuste estacional");

        Producto prod = new Producto(1, 1, "P01", "Lomo", "",
                new BigDecimal("35.00"), new BigDecimal("15.00"), true);
        Insumo ins = new Insumo(2L, "INS-2", "Lomo Fino", "KG",
                new BigDecimal("10.00"), new BigDecimal("2.00"), new BigDecimal("28.00"));

        HistorialPrecioDAO histDao = (HistorialPrecioDAO) Proxy.newProxyInstance(
                HistorialPrecioDAO.class.getClassLoader(),
                new Class<?>[]{HistorialPrecioDAO.class},
                (proxy, method, args) -> List.of(hp));
        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> List.of(prod));
        InsumoDAO insDao = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> List.of(ins));

        HistorialPreciosService service = new HistorialPreciosService(
                histDao, prodDao, insDao, HistorialPreciosServiceUnitTest::dummyConnection);

        List<HistorialPrecio> historial = service.listarHistorial();
        assertEquals(1, historial.size());
        assertEquals("Ajuste estacional", historial.get(0).getMotivo());

        HistorialPreciosService.CatalogoPreciosData catalogos = service.listarCatalogosPrecios();
        assertEquals(1, catalogos.productos().size());
        assertEquals(1, catalogos.insumos().size());

        HistorialPreciosService.CatalogoPreciosData vacio = new HistorialPreciosService.CatalogoPreciosData(null, null);
        assertEquals(0, vacio.productos().size());
        assertEquals(0, vacio.insumos().size());
    }

    @Test
    @DisplayName("Propaga SQLException ante fallo consultando historial")
    void debePropagarSqlException() {
        HistorialPrecioDAO failDao = (HistorialPrecioDAO) Proxy.newProxyInstance(
                HistorialPrecioDAO.class.getClassLoader(),
                new Class<?>[]{HistorialPrecioDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("Error consultando historial_precios");
                });
        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> List.of());
        InsumoDAO insDao = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> List.of());

        HistorialPreciosService service = new HistorialPreciosService(
                failDao, prodDao, insDao, HistorialPreciosServiceUnitTest::dummyConnection);
        assertThrows(SQLException.class, service::listarHistorial);
    }
}
