package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.ProveedorDAO;
import com.foodcore.model.Insumo;
import com.foodcore.model.Proveedor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link ProveedorGestionService} (PR-46 / F-TEST-035).
 */
class ProveedorGestionServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                ProveedorGestionServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Ejecuta CRUD de proveedores y filtra insumos con stock bajo o respaldo acotado")
    void debeEjecutarCrudProveedoresYFiltrarStockBajo() throws Exception {
        Proveedor prov = new Proveedor();
        prov.setIdProveedor(3);
        prov.setRazonSocial("Distribuidora Lima SAC");
        AtomicBoolean actualizado = new AtomicBoolean(false);
        AtomicBoolean estadoCambiado = new AtomicBoolean(false);

        ProveedorDAO provDao = (ProveedorDAO) Proxy.newProxyInstance(
                ProveedorDAO.class.getClassLoader(),
                new Class<?>[]{ProveedorDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> List.of(prov);
                    case "insertar" -> 3;
                    case "actualizar" -> {
                        actualizado.set(true);
                        yield true;
                    }
                    case "cambiarEstado" -> {
                        estadoCambiado.set(true);
                        yield true;
                    }
                    default -> null;
                });

        Insumo bajo = new Insumo(1L, "INS-1", "Tomate", "KG",
                new BigDecimal("2.00"), new BigDecimal("5.00"), BigDecimal.TEN);
        Insumo normal = new Insumo(2L, "INS-2", "Arroz", "KG",
                new BigDecimal("50.00"), new BigDecimal("10.00"), BigDecimal.TEN);

        InsumoDAO insDaoConBajo = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> List.of(bajo, normal));

        ProveedorGestionService service = new ProveedorGestionService(
                provDao, insDaoConBajo, ProveedorGestionServiceUnitTest::dummyConnection);

        assertEquals(1, service.listarTodos().size());
        service.insertar(prov);
        service.actualizar(prov);
        service.cambiarEstado(3, false);
        assertTrue(actualizado.get());
        assertTrue(estadoCambiado.get());

        List<Insumo> criticos = service.listarInsumosStockBajo(5);
        assertEquals(1, criticos.size());
        assertEquals("Tomate", criticos.get(0).getNombre());

        InsumoDAO insDaoSinBajo = (InsumoDAO) Proxy.newProxyInstance(
                InsumoDAO.class.getClassLoader(),
                new Class<?>[]{InsumoDAO.class},
                (proxy, method, args) -> List.of(normal, normal));
        ProveedorGestionService serviceFallback = new ProveedorGestionService(
                provDao, insDaoSinBajo, ProveedorGestionServiceUnitTest::dummyConnection);
        assertEquals(1, serviceFallback.listarInsumosStockBajo(1).size());
        assertEquals(0, serviceFallback.listarInsumosStockBajo(-2).size());
    }
}
