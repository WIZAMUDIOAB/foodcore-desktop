package com.foodcore.service;

import com.foodcore.dao.ComboDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.ProductoPersonalizacionDAO;
import com.foodcore.model.Producto;
import com.foodcore.model.ProductoVariante;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link MozoOrdenService} (PR-46 / F-TEST-034).
 */
class MozoOrdenServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                MozoOrdenServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Lista productos disponibles enriquecidos y retorna lista vacía ante fallo o conexión nula")
    void debeListarProductosEnriquecidosYManejarFalloDeConexion() {
        Producto p = new Producto(1, 1, "P01", "Pizza", "",
                new BigDecimal("35.00"), new BigDecimal("12.00"), true);
        ProductoVariante v = ProductoVariante.conPrecioFijo(1, "Mediana", new BigDecimal("35.00"), 1);

        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> List.of(p));
        ProductoPersonalizacionDAO persDao = (ProductoPersonalizacionDAO) Proxy.newProxyInstance(
                ProductoPersonalizacionDAO.class.getClassLoader(),
                new Class<?>[]{ProductoPersonalizacionDAO.class},
                (proxy, method, args) -> "listarVariantesPorProductos".equals(method.getName())
                        ? Map.of(1, List.of(v)) : Map.of());
        ComboDAO comboDao = (ComboDAO) Proxy.newProxyInstance(
                ComboDAO.class.getClassLoader(),
                new Class<?>[]{ComboDAO.class},
                (proxy, method, args) -> Map.of());

        MozoOrdenService serviceOk = new MozoOrdenService(
                prodDao, persDao, comboDao, MozoOrdenServiceUnitTest::dummyConnection);
        List<Producto> lista = serviceOk.listarProductosDisponiblesConOpciones();
        assertEquals(1, lista.size());
        assertEquals(1, lista.get(0).getVariantes().size());

        MozoOrdenService serviceConnNull = new MozoOrdenService(prodDao, persDao, comboDao, () -> null);
        assertTrue(serviceConnNull.listarProductosDisponiblesConOpciones().isEmpty());

        MozoOrdenService serviceError = new MozoOrdenService(prodDao, persDao, comboDao, () -> {
            throw new SQLException("Timeout de red");
        });
        assertTrue(serviceError.listarProductosDisponiblesConOpciones().isEmpty());
    }
}
