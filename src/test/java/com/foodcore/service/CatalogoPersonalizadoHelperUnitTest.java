package com.foodcore.service;

import com.foodcore.dao.ComboDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.ProductoPersonalizacionDAO;
import com.foodcore.model.Combo;
import com.foodcore.model.ComboDetalle;
import com.foodcore.model.Producto;
import com.foodcore.model.ProductoModificador;
import com.foodcore.model.ProductoVariante;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link CatalogoPersonalizadoHelper} (PR-45 / F-TEST-023).
 */
class CatalogoPersonalizadoHelperUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                CatalogoPersonalizadoHelperUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Enriquece productos con variantes, modificadores y combos compuestos")
    void debeListarYEnriquecerProductosConOpcionesYCombos() throws Exception {
        Producto burger = new Producto(10, 1, "P010", "Burger Clásica", "",
                new BigDecimal("22.00"), new BigDecimal("8.00"), true);
        Producto duo = new Producto(20, 2, "C020", "Dúo Combo", "",
                new BigDecimal("39.90"), new BigDecimal("14.00"), true);

        ProductoVariante varDoble = ProductoVariante.conPrecioAdicional(10, "Doble Carne", new BigDecimal("6.00"), 1);
        ProductoModificador modSinCebolla = new ProductoModificador();
        modSinCebolla.setIdModificador(100);
        modSinCebolla.setNombre("Sin cebolla");

        Combo comboDuo = new Combo();
        comboDuo.setIdCombo(7);
        ComboDetalle detalleCombo = new ComboDetalle();
        detalleCombo.setIdProducto(10);
        detalleCombo.setCantidad(2);
        comboDuo.setDetalles(List.of(detalleCombo));

        ProductoDAO productoDAO = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> {
                    if ("listarProductosDisponibles".equals(method.getName())) {
                        return List.of(burger, duo);
                    }
                    return List.of();
                });

        ProductoPersonalizacionDAO persDAO = (ProductoPersonalizacionDAO) Proxy.newProxyInstance(
                ProductoPersonalizacionDAO.class.getClassLoader(),
                new Class<?>[]{ProductoPersonalizacionDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarVariantesPorProductos" -> Map.of(10, List.of(varDoble));
                    case "listarModificadoresPorProductos" -> Map.of(10, List.of(modSinCebolla));
                    default -> Map.of();
                });

        ComboDAO comboDAO = (ComboDAO) Proxy.newProxyInstance(
                ComboDAO.class.getClassLoader(),
                new Class<?>[]{ComboDAO.class},
                (proxy, method, args) -> {
                    if ("listarMapaCombosActivosPorProducto".equals(method.getName())) {
                        return Map.of(20, comboDuo);
                    }
                    return Map.of();
                });

        List<Producto> resultado = CatalogoPersonalizadoHelper.listarProductosDisponiblesConOpciones(
                dummyConnection(), productoDAO, persDAO, comboDAO);

        assertEquals(2, resultado.size());
        assertEquals(1, burger.getVariantes().size());
        assertEquals(1, burger.getModificadores().size());
        assertFalse(burger.isEsCombo());
        assertTrue(duo.isEsCombo());
        assertEquals(7, duo.getIdCombo());
        assertEquals(1, duo.getComboComponentes().size());
    }

    @Test
    @DisplayName("Omite enriquecimiento si la lista es nula o vacía y exige DAOs no nulos cuando hay elementos")
    void debeManejarListaVaciaYNulaYValidarDependencias() throws Exception {
        ProductoPersonalizacionDAO persFail = (ProductoPersonalizacionDAO) Proxy.newProxyInstance(
                ProductoPersonalizacionDAO.class.getClassLoader(),
                new Class<?>[]{ProductoPersonalizacionDAO.class},
                (proxy, method, args) -> {
                    throw new AssertionError("No debería consultarse con lista vacía");
                });
        ComboDAO comboDAO = (ComboDAO) Proxy.newProxyInstance(
                ComboDAO.class.getClassLoader(),
                new Class<?>[]{ComboDAO.class},
                (proxy, method, args) -> Map.of());

        CatalogoPersonalizadoHelper.enriquecerListaProductos(dummyConnection(), null, persFail, comboDAO);
        CatalogoPersonalizadoHelper.enriquecerListaProductos(dummyConnection(), List.of(), persFail, comboDAO);

        Producto p = new Producto();
        p.setIdProducto(1);
        assertThrows(NullPointerException.class,
                () -> CatalogoPersonalizadoHelper.enriquecerListaProductos(
                        dummyConnection(), List.of(p), null, comboDAO));
        assertThrows(NullPointerException.class,
                () -> CatalogoPersonalizadoHelper.listarProductosDisponiblesConOpciones(
                        dummyConnection(), null, persFail, comboDAO));
    }
}
