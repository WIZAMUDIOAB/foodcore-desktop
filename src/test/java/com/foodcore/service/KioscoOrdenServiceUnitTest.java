package com.foodcore.service;

import com.foodcore.dao.PedidoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.model.Categoria;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.Producto;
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
 * Pruebas unitarias puras para {@link KioscoOrdenService} (PR-46 / F-TEST-031).
 */
class KioscoOrdenServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                KioscoOrdenServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Lista categorías y productos disponibles y registra pedido kiosco con sus ítems")
    void debeListarCatalogoYRegistrarPedidoKiosco() throws Exception {
        Categoria cat = new Categoria(1, "Bebidas", "Frías", true);
        Producto prod = new Producto(5, 1, "B05", "Limonada", "",
                new BigDecimal("10.00"), new BigDecimal("3.00"), true);
        AtomicInteger detallesInsertados = new AtomicInteger(0);

        ProductoDAO prodDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarCategorias" -> List.of(cat);
                    case "listarProductosDisponibles" -> List.of(prod);
                    default -> List.of();
                });

        PedidoDAO pedDao = (PedidoDAO) Proxy.newProxyInstance(
                PedidoDAO.class.getClassLoader(),
                new Class<?>[]{PedidoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "crearPedido" -> 88;
                    case "insertarDetallePedido" -> {
                        detallesInsertados.incrementAndGet();
                        yield 101;
                    }
                    default -> 0;
                });

        KioscoOrdenService service = new KioscoOrdenService(
                prodDao, pedDao, KioscoOrdenServiceUnitTest::dummyConnection);

        assertEquals(1, service.listarCategorias().size());
        assertEquals(1, service.listarProductosDisponibles().size());

        Pedido pedido = new Pedido();
        pedido.setIdUsuario(4);
        pedido.setNumeroMesa("K-03");
        DetallePedido d1 = new DetallePedido();
        d1.setIdProducto(5);
        d1.setCantidad(2);
        service.registrarPedidoKiosco(pedido, List.of(d1));

        assertEquals(88, pedido.getIdPedido());
        assertEquals(88, d1.getIdPedido());
        assertEquals(1, detallesInsertados.get());
    }

    @Test
    @DisplayName("Aplica respaldo numérico de orden kiosco ante SQLException y propaga errores de lectura")
    void debeAplicarRespaldoAnteErrorRegistroYPropagarLectura() {
        ProductoDAO failProdDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("Fallo catálogo");
                });
        PedidoDAO failPedDao = (PedidoDAO) Proxy.newProxyInstance(
                PedidoDAO.class.getClassLoader(),
                new Class<?>[]{PedidoDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("BD offline");
                });

        KioscoOrdenService service = new KioscoOrdenService(
                failProdDao, failPedDao, KioscoOrdenServiceUnitTest::dummyConnection);

        assertThrows(SQLException.class, service::listarCategorias);
        assertThrows(SQLException.class, service::listarProductosDisponibles);

        Pedido orden = new Pedido();
        orden.setIdUsuario(4);
        orden.setNumeroMesa("K-07");
        service.registrarPedidoKiosco(orden, List.of());
        assertEquals(9107, orden.getIdPedido());
    }
}
