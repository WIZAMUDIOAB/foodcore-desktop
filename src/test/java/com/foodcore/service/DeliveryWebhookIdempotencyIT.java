package com.foodcore.service;

import com.foodcore.model.Pedido;
import com.foodcore.support.MySqlIntegrationTestSupport;
import com.foodcore.util.ConexionBD;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prueba de integración concurrente de idempotencia y transaccionalidad ACID para
 * {@link DeliveryWebhookService} sobre {@link com.foodcore.tx.TransactionManager} (PR-08 / F-CONC-003).
 */
class DeliveryWebhookIdempotencyIT {

    @BeforeEach
    void setUp() {
        MySqlIntegrationTestSupport.inicializarEntornoMySql();
    }

    @Test
    @DisplayName("PR-08 IT: Webhooks concurrentes con la misma orden_id producen exactamente 1 pedido y devuelven idéntico idPedido")
    void webhooksConcurrentesMismaOrdenSonIdempotentes() throws Exception {
        int idProducto;
        try (Connection conn = ConexionBD.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT id_producto FROM producto WHERE disponible = 1 AND precio_venta > 0 LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next(), "Debe existir al menos un producto disponible en seed de prueba");
            idProducto = rs.getInt("id_producto");
        }

        String ordenId = UUID.randomUUID().toString();
        String payloadJson = """
                {
                  "plataforma": "RAPPI",
                  "orden_id": "%s",
                  "cliente": {
                    "nombre": "Cliente Concurrencia",
                    "telefono": "999888777",
                    "direccion": "Av. Larco 123"
                  },
                  "items": [
                    { "id_producto": %d, "cantidad": 2, "notas": "Sin ají" }
                  ]
                }
                """.formatted(ordenId, idProducto);

        try {
            DeliveryWebhookService webhookService = new DeliveryWebhookService();
            int hilos = 4;
            CountDownLatch ready = new CountDownLatch(hilos);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Pedido>> futures = new ArrayList<>();

            try (ExecutorService pool = Executors.newFixedThreadPool(hilos)) {
                for (int i = 0; i < hilos; i++) {
                    Callable<Pedido> task = () -> {
                        ready.countDown();
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                        return webhookService.procesarPayloadJson(payloadJson);
                    };
                    futures.add(pool.submit(task));
                }
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                start.countDown();

                Set<Integer> idsRetornados = new HashSet<>();
                for (Future<Pedido> f : futures) {
                    Pedido res = f.get(15, TimeUnit.SECONDS);
                    assertNotNull(res);
                    assertTrue(res.getIdPedido() > 0);
                    assertEquals(1, res.getDetalles().size());
                    idsRetornados.add(res.getIdPedido());
                }
                assertEquals(1, idsRetornados.size(),
                        "Todos los hilos concurrentes deben recibir exactamente el mismo idPedido idempotente");
            }

            try (Connection conn = ConexionBD.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT COUNT(*) FROM pedido WHERE idempotency_key = ?")) {
                ps.setString(1, ordenId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1), "La tabla pedido debe contener exactamente 1 registro para la orden");
                }
            }
        } finally {
            try (Connection conn = ConexionBD.getConnection();
                 PreparedStatement psDet = conn.prepareStatement(
                         "DELETE dp FROM detalle_pedido dp JOIN pedido p ON dp.id_pedido = p.id_pedido WHERE p.idempotency_key = ?");
                 PreparedStatement psPed = conn.prepareStatement(
                         "DELETE FROM pedido WHERE idempotency_key = ?")) {
                psDet.setString(1, ordenId);
                psDet.executeUpdate();
                psPed.setString(1, ordenId);
                psPed.executeUpdate();
            }
        }
    }
}
