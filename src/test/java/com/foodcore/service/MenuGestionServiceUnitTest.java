package com.foodcore.service;

import com.foodcore.dao.CategoriaDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.model.Categoria;
import com.foodcore.model.Producto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Pruebas unitarias puras para {@link MenuGestionService} (PR-46 / F-TEST-033).
 */
class MenuGestionServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                MenuGestionServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Gestiona productos y resuelve o crea categoría por nombre insensible a mayúsculas")
    void debeGestionarMenuYResolverOCrearCategoria() throws Exception {
        AtomicInteger prodOps = new AtomicInteger();

        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarCategorias" -> List.of(new Categoria(4, "Postres", "", true));
                    case "crear" -> {
                        prodOps.incrementAndGet();
                        yield 25;
                    }
                    case "actualizar" -> {
                        prodOps.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });

        CategoriaDAO catDao = (CategoriaDAO) Proxy.newProxyInstance(
                CategoriaDAO.class.getClassLoader(),
                new Class<?>[]{CategoriaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodas" -> List.of(new Categoria(4, "Postres", "", true));
                    case "crear" -> 99;
                    default -> null;
                });

        MenuGestionService service = new MenuGestionService(
                prodDao, catDao, MenuGestionServiceUnitTest::dummyConnection);

        assertEquals(1, service.listarCategoriasProductos().size());

        Producto p = new Producto(0, 4, "POS-01", "Tres Leches", "",
                new BigDecimal("14.00"), new BigDecimal("5.00"), true);
        service.crearProducto(p);
        service.actualizarProducto(p);
        assertEquals(2, prodOps.get());

        MenuGestionService.CategoriaResultado existente = service.resolverOCrearCategoria("postres");
        assertEquals(4, existente.idCategoria());
        assertNull(existente.nuevaCategoriaCreada());

        MenuGestionService.CategoriaResultado creada = service.resolverOCrearCategoria("Bebidas Calientes");
        assertEquals(99, creada.idCategoria());
        assertNotNull(creada.nuevaCategoriaCreada());
        assertEquals("Bebidas Calientes", creada.nuevaCategoriaCreada().getNombre());
    }
}
