package com.foodcore.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.service.PedidoService;
import io.javalin.Javalin;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KdsControllerCamposDeliveryUnitTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final LocalDateTime FECHA_FIJA = LocalDateTime.of(2026, 6, 15, 19, 30);

    @Test
    @DisplayName("Expone tipo_pedido DELIVERY y cliente_nombre en /api/kds/comandas e items y valida transiciones")
    void exponeCamposDeliveryYValidaTransicionesEnKdsController() throws Exception {
        Pedido pDelivery = new Pedido(101, 4, null, "DL-101", "EN_COCINA", new BigDecimal("64.00"));
        pDelivery.setTipoPedido("DELIVERY");
        pDelivery.setClienteNombre("Lucía Ramos");
        pDelivery.setIdUsuarioCreador(7);
        pDelivery.setFechaHora(FECHA_FIJA);

        Pedido pMesaSinOpcionales = new Pedido(102, 5, null, "03", "EN_PREPARACION", new BigDecimal("25.00"));
        pMesaSinOpcionales.setTipoPedido("  ");
        pMesaSinOpcionales.setClienteNombre("  ");
        pMesaSinOpcionales.setIdUsuarioCreador(null);
        pMesaSinOpcionales.setFechaHora(null);

        Pedido pVacio = new Pedido(103, 5, null, "09", "ABIERTO", new BigDecimal("10.00"));

        DetallePedido dDelivery = new DetallePedido(1, 101, 10, 2,
                new BigDecimal("32.00"), new BigDecimal("64.00"), "Embalar salsa aparte");
        dDelivery.setNombreProducto("Combo Dúo");
        dDelivery.setNombreVariante("Familiar");
        dDelivery.setModificadoresTexto("Sin picante");
        dDelivery.setEstadoCocina("PENDIENTE");
        dDelivery.setEnviadoEn(FECHA_FIJA);
        dDelivery.setIdCombo(4);
        dDelivery.setComboComponentesTexto("2 Pollos + Papas");
        dDelivery.setNumeroMesa("DL-101");
        dDelivery.setTipoPedido("DELIVERY");
        dDelivery.setClienteNombre("Lucía Ramos");

        DetallePedido dBasico = new DetallePedido(2, 102, 11, 1,
                new BigDecimal("25.00"), new BigDecimal("25.00"), null);
        dBasico.setNombreProducto("Inca Kola");
        dBasico.setNombreVariante("");
        dBasico.setModificadoresTexto("");
        dBasico.setNotasPreparacion(null);
        dBasico.setEstadoCocina(null);
        dBasico.setEnviadoEn(null);
        dBasico.setNumeroMesa(null);
        dBasico.setTipoPedido("");
        dBasico.setClienteNombre(null);

        PedidoService pedidoStub = (PedidoService) Proxy.newProxyInstance(
                PedidoService.class.getClassLoader(),
                new Class<?>[]{PedidoService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarPedidosPendientesCocina" -> List.of(pDelivery, pMesaSinOpcionales, pVacio);
                    case "listarItemsPendientesCocina" -> List.of(dDelivery, dBasico);
                    case "obtenerEstadoCocinaDetalle" -> {
                        int id = (Integer) args[0];
                        if (id == 1) {
                            yield "PENDIENTE";
                        }
                        if (id == 2) {
                            yield "ENTREGADO";
                        }
                        yield null;
                    }
                    case "marcarItemEstadoYActualizarPedidoKds" -> true;
                    case "listarItemsPendientesCocinaPorPedido" -> List.of(dDelivery);
                    case "marcarDetalleEstado" -> true;
                    case "actualizarEstadoPedido" -> true;
                    default -> null;
                }
        );

        KdsController controller = new KdsController(new ApiState(), pedidoStub);
        Javalin app = Javalin.create(cfg -> {
            cfg.startup.showJavalinBanner = false;
            cfg.routes.get("/api/kds/comandas", controller::handleKdsComandas);
            cfg.routes.get("/api/kds/items", controller::handleKdsItems);
            cfg.routes.patch("/api/kds/items/{id}/estado", controller::handleActualizarEstadoItemKds);
        });
        app.start(0);
        try {
            int port = app.port();
            HttpClient client = HttpClient.newHttpClient();

            HttpResponse<String> resComandas = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/kds/comandas")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, resComandas.statusCode());
            JsonNode comandasJson = MAPPER.readTree(resComandas.body());
            assertEquals(2, comandasJson.size());
            assertEquals("DELIVERY", comandasJson.get(0).get("tipo_pedido").asText());
            assertEquals("Lucía Ramos", comandasJson.get(0).get("cliente_nombre").asText());
            assertFalse(comandasJson.get(1).has("tipo_pedido"));
            assertFalse(comandasJson.get(1).has("cliente_nombre"));

            HttpResponse<String> resItems = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/kds/items")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, resItems.statusCode());
            JsonNode itemsJson = MAPPER.readTree(resItems.body());
            assertEquals(2, itemsJson.size());
            assertEquals("DELIVERY", itemsJson.get(0).get("tipo_pedido").asText());
            assertEquals("Lucía Ramos", itemsJson.get(0).get("cliente_nombre").asText());
            assertEquals("01", itemsJson.get(1).get("numero_mesa").asText());
            assertFalse(itemsJson.get(1).has("tipo_pedido"));

            assertEquals(400, patchEstado(client, port, 0, "{\"estado\":\"LISTO\"}").statusCode());
            assertEquals(400, patchEstado(client, port, 1, "{}").statusCode());
            assertEquals(400, patchEstado(client, port, 1, "{\"estado\":\"INVALIDO\"}").statusCode());
            assertEquals(404, patchEstado(client, port, 99, "{\"estado\":\"LISTO\"}").statusCode());
            assertEquals(409, patchEstado(client, port, 2, "{\"estado\":\"CANCELADO\"}").statusCode());
            assertEquals(200, patchEstado(client, port, 1, "{\"estado\":\"EN_PREPARACION\"}").statusCode());
            assertTrue(controller.marcarEntregado(101));
            assertFalse(controller.marcarEntregado(0));
        } finally {
            app.stop();
        }
    }

    private static HttpResponse<String> patchEstado(HttpClient client, int port, int idDetalle, String body)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/kds/items/" + idDetalle + "/estado"))
                        .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
