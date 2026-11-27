package com.foodcore.service;

import com.foodcore.dao.PedidoDAO;
import com.foodcore.model.Pedido;
import com.foodcore.model.Usuario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryGestionServiceUnitTest {

    @AfterEach
    void limpiarSesion() {
        AuthService.logout();
    }

    @Test
    @DisplayName("Delega listado, alta delivery rápida con actor de sesión y actualización en PedidoDAO")
    void delegaEnPedidoDaoYExigeActorYSesion() throws Exception {
        AtomicInteger actorCapturado = new AtomicInteger();
        AtomicReference<String> estadoCapturado = new AtomicReference<>();
        AtomicReference<String> keyCapturada = new AtomicReference<>();

        Pedido pedidoEsperado = new Pedido();
        pedidoEsperado.setIdPedido(101);
        pedidoEsperado.setTipoPedido("DELIVERY");
        pedidoEsperado.setTotal(new BigDecimal("45.90"));

        PedidoDAO pedidoDaoStub = (PedidoDAO) Proxy.newProxyInstance(
                PedidoDAO.class.getClassLoader(),
                new Class<?>[]{PedidoDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarPedidosDeliveryRecientes" -> List.of(pedidoEsperado);
                    case "registrarDeliveryRapido" -> {
                        actorCapturado.set((Integer) args[1]);
                        keyCapturada.set((String) args[9]);
                        yield null;
                    }
                    case "actualizarEstadoYRepartidor" -> {
                        estadoCapturado.set((String) args[2]);
                        yield null;
                    }
                    default -> defaultForType(method.getReturnType());
                }
        );

        Connection connStub = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> defaultForType(method.getReturnType())
        );

        DeliveryGestionService service = new DeliveryGestionService(pedidoDaoStub, () -> connStub);

        // Validaciones de entradas y ausencia de sesión autenticada
        assertThrows(IllegalArgumentException.class, () -> service.registrarDeliveryRapido(
                "Lucía", "999", "Calle 1", "", new BigDecimal("-1.00"), new BigDecimal("20.00")));
        assertThrows(IllegalStateException.class, () -> service.registrarDeliveryRapido(
                "Lucía", "999", "Calle 1", "", new BigDecimal("5.00"), new BigDecimal("45.90")));

        Usuario cajero = new Usuario(23, 23, 2, "cajero23", "hash", true);
        cajero.setNombreRol("CAJERO");
        AuthService.setUsuarioSesionActual(cajero);

        service.registrarDeliveryRapido(
                "Lucía Ramos", "981234567", "Calle Los Pinos 230", "Parque",
                new BigDecimal("5.00"), new BigDecimal("45.90"));
        assertEquals(23, actorCapturado.get());
        assertNotNull(keyCapturada.get());
        assertTrue(keyCapturada.get().length() >= 32);

        List<Pedido> recientes = service.listarPedidosDeliveryRecientes(20);
        assertEquals(1, recientes.size());
        assertEquals(new BigDecimal("45.90"), recientes.get(0).getTotal());

        assertThrows(IllegalArgumentException.class,
                () -> service.actualizarEstadoYRepartidor(0, "EN_CAMINO", "Juan"));
        assertThrows(IllegalArgumentException.class,
                () -> service.actualizarEstadoYRepartidor(101, "   ", "Juan"));

        service.actualizarEstadoYRepartidor(101, "EN_CAMINO", "Juan Pérez");
        assertEquals("EN_CAMINO", estadoCapturado.get());
    }

    private static Object defaultForType(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        return null;
    }
}
