package com.foodcore.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.Producto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pruebas de precisión monetaria para {@link ApiPedidoJsonMapper} (F-FIN-003).
 */
class ApiPedidoJsonMapperPrecisionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void serializaPedidosYProductosConEscalaExactaSinDouble() throws Exception {
        Pedido p = new Pedido(42, 2, 1, "01", "REGISTRADO", new BigDecimal("12345.67"));
        p.setIdempotencyKey("uuid-exact-1");
        DetallePedido det1 = new DetallePedido(1, 42, 10, "Item A", 1,
                new BigDecimal("0.10"), new BigDecimal("0.10"), "");
        DetallePedido det2 = new DetallePedido(2, 42, 11, "Item B", 1,
                new BigDecimal("19.995"), new BigDecimal("19.995"), "");

        ObjectNode pedNode = ApiPedidoJsonMapper.construirRespuestaPedido(MAPPER, p, List.of(det1, det2), false);
        JsonNode parsedPed = JsonMoneyParser.readTreeExact(MAPPER, pedNode.toString());
        assertEquals(0, new BigDecimal("12345.67").compareTo(parsedPed.get("total").decimalValue()));
        assertEquals(0, new BigDecimal("0.10").compareTo(
                parsedPed.get("items").get(0).get("precio_unitario").decimalValue()));
        assertEquals(0, new BigDecimal("20.00").compareTo(
                parsedPed.get("items").get(1).get("subtotal").decimalValue()));

        Producto prod = new Producto(10, 1, "P-10", "Producto Exacto", "Desc",
                new BigDecimal("19.995"), new BigDecimal("8.00"), true);
        ObjectNode prodPriv = ApiPedidoJsonMapper.construirJsonProducto(MAPPER, prod);
        ObjectNode prodPub = ApiPedidoJsonMapper.construirJsonProductoPublico(MAPPER, prod);
        assertEquals(0, new BigDecimal("20.00").compareTo(
                JsonMoneyParser.readTreeExact(MAPPER, prodPriv.toString()).get("precio").decimalValue()));
        assertEquals(0, new BigDecimal("20.00").compareTo(
                JsonMoneyParser.readTreeExact(MAPPER, prodPub.toString()).get("precio").decimalValue()));

        Producto prodNulo = new Producto(11, 1, "P-11", "Nulo", "Desc", null, BigDecimal.ZERO, true);
        ObjectNode prodNuloNode = ApiPedidoJsonMapper.construirJsonProducto(MAPPER, prodNulo);
        assertEquals(0, BigDecimal.ZERO.compareTo(
                JsonMoneyParser.readTreeExact(MAPPER, prodNuloNode.toString()).get("precio").decimalValue()));
    }
}
