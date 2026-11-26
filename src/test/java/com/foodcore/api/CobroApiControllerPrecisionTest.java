package com.foodcore.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.foodcore.api.security.ApiSecurityFilter;
import com.foodcore.api.security.AuthRateLimiter;
import com.foodcore.api.security.JwtService;
import com.foodcore.api.security.TokenBlacklistService;
import com.foodcore.model.Caja;
import com.foodcore.model.Venta;
import com.foodcore.service.api.ApiOperacionesPort;
import io.javalin.Javalin;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas de precisión monetaria en {@link JsonMoneyParser} y {@link CobroApiController}
 * (F-FIN-001): 0 pérdidas de precisión IEEE-754 al recibir o responder JSON.
 */
class CobroApiControllerPrecisionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] TEST_SECRET =
            "FoodCore_PR01_CobroPrecision_Test_Secret_32B".getBytes(StandardCharsets.UTF_8);

    @Test
    void parserRechazaNoFinitosNegativosYTiposInvalidosYRedondeaHalfUp() throws Exception {
        JsonNode root = JsonMoneyParser.readTreeExact(MAPPER,
                "{\"a\":0.10,\"b\":0.20,\"c\":\"19.995\",\"d\":12345.67,\"e\":9999999.99,"
                        + "\"neg\":-0.01,\"nan\":\"NaN\",\"inf\":\"Infinity\",\"txt\":\"abc\",\"bool\":true}");

        BigDecimal a = JsonMoneyParser.parseNonNegative(root, "a", null);
        BigDecimal b = JsonMoneyParser.parseNonNegative(root, "b", null);
        assertEquals(new BigDecimal("0.30"), a.add(b));
        assertEquals(new BigDecimal("20.00"), JsonMoneyParser.parseNonNegative(root, "c", null));
        assertEquals(new BigDecimal("12345.67"), JsonMoneyParser.parseNonNegative(root, "d", null));
        assertEquals(new BigDecimal("9999999.99"), JsonMoneyParser.parseNonNegative(root, "e", null));
        assertEquals(new BigDecimal("0.00"), JsonMoneyParser.parseNonNegative(root, "ausente", BigDecimal.ZERO));

        assertThrows(IllegalArgumentException.class, () -> JsonMoneyParser.parseNonNegative(root, "neg", null));
        assertThrows(IllegalArgumentException.class, () -> JsonMoneyParser.parseNonNegative(root, "nan", null));
        assertThrows(IllegalArgumentException.class, () -> JsonMoneyParser.parseNonNegative(root, "inf", null));
        assertThrows(IllegalArgumentException.class, () -> JsonMoneyParser.parseNonNegative(root, "txt", null));
        assertThrows(IllegalArgumentException.class, () -> JsonMoneyParser.parseNonNegative(root, "bool", null));
    }

    @Test
    void cobroApiPreservaBigDecimalExactoEnAperturaEstadoCierreYCobro() throws Exception {
        RecordingOperacionesPort port = new RecordingOperacionesPort();
        ApiState state = new ApiState();
        JwtService jwtService = new JwtService(TEST_SECRET);
        ApiSecurityFilter securityFilter = new ApiSecurityFilter(
                state, jwtService, new AuthRateLimiter(), TokenBlacklistService.crearAisladoEnMemoria());
        CobroApiController cobroCtrl = new CobroApiController(state, port);

        Javalin app = Javalin.create(config -> {
            config.startup.showJavalinBanner = false;
            config.routes.before("/api/*", securityFilter::handle);
            config.routes.get("/api/caja/estado", cobroCtrl::handleCajaEstado);
            config.routes.post("/api/caja/abrir", cobroCtrl::handleCajaAbrir);
            config.routes.post("/api/caja/cerrar", cobroCtrl::handleCajaCerrar);
            config.routes.post("/api/caja/cobrar", cobroCtrl::handleCajaCobrar);
        });

        app.start(0);
        try {
            int portNum = app.port();
            HttpClient client = HttpClient.newHttpClient();
            String tokenCajero = jwtService.generarToken(2, "cajero1", "CAJERO");

            HttpResponse<String> abrir = post(client, portNum, "/api/caja/abrir",
                    "{\"nombre_caja\":\"Caja Exacta\",\"monto_inicial\":9999999.99}", tokenCajero);
            assertEquals(200, abrir.statusCode());
            assertEquals(new BigDecimal("9999999.99"), port.lastMontoInicial.get());
            JsonNode abrirJson = JsonMoneyParser.readTreeExact(MAPPER, abrir.body());
            assertEquals(new BigDecimal("9999999.99"), abrirJson.get("monto_inicial").decimalValue());

            HttpResponse<String> abrirRedondeo = post(client, portNum, "/api/caja/abrir",
                    "{\"monto_inicial\":19.995}", tokenCajero);
            assertEquals(200, abrirRedondeo.statusCode());
            assertEquals(new BigDecimal("20.00"), port.lastMontoInicial.get());

            assertEquals(400, post(client, portNum, "/api/caja/abrir",
                    "{\"monto_inicial\":\"NaN\"}", tokenCajero).statusCode());
            assertEquals(400, post(client, portNum, "/api/caja/cerrar",
                    "{\"efectivo_fisico_contado\":-1.00}", tokenCajero).statusCode());
            assertEquals(400, post(client, portNum, "/api/caja/cobrar",
                    "{\"id_pedido\":1,\"monto_recibido\":\"Infinity\"}", tokenCajero).statusCode());

            HttpResponse<String> estado = get(client, portNum, "/api/caja/estado", tokenCajero);
            assertEquals(200, estado.statusCode());
            JsonNode estadoJson = JsonMoneyParser.readTreeExact(MAPPER, estado.body());
            assertEquals(0, new BigDecimal("12345.67").compareTo(estadoJson.get("total_ventas").decimalValue()));
            assertEquals(0, new BigDecimal("0.30").compareTo(estadoJson.get("total_gastos").decimalValue()));

            HttpResponse<String> cerrar = post(client, portNum, "/api/caja/cerrar",
                    "{\"efectivo_fisico_contado\":12345.67}", tokenCajero);
            assertEquals(200, cerrar.statusCode());
            assertEquals(new BigDecimal("12345.67"), port.lastMontoCierre.get());

            HttpResponse<String> cobrar = post(client, portNum, "/api/caja/cobrar",
                    "{\"id_pedido\":10,\"tipo_comprobante\":\"BOLETA\",\"medio_pago\":\"EFECTIVO\",\"monto_recibido\":19.99}",
                    tokenCajero);
            assertEquals(200, cobrar.statusCode());
            assertNotNull(port.lastSolicitudCobro.get());
            assertEquals(new BigDecimal("19.99"), port.lastSolicitudCobro.get().montoRecibidoOpt());
            JsonNode cobrarJson = JsonMoneyParser.readTreeExact(MAPPER, cobrar.body());
            assertEquals(0, new BigDecimal("19.99").compareTo(cobrarJson.get("total").decimalValue()));
            assertEquals(0, new BigDecimal("0.30").compareTo(cobrarJson.get("vuelto").decimalValue()));
            assertTrue(cobrar.body().contains("12345") || cobrar.body().contains("19.99"));
        } finally {
            app.stop();
        }
    }

    private static HttpResponse<String> get(HttpClient client, int port, String path, String token) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient client, int port, String path, String body, String token)
            throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static final class RecordingOperacionesPort implements ApiOperacionesPort {
        private final AtomicReference<BigDecimal> lastMontoInicial = new AtomicReference<>();
        private final AtomicReference<BigDecimal> lastMontoCierre = new AtomicReference<>();
        private final AtomicReference<SolicitudCobroCaja> lastSolicitudCobro = new AtomicReference<>();

        @Override
        public List<com.foodcore.model.Producto> listarCatalogoProductos(boolean soloDisponibles) {
            return List.of();
        }

        @Override
        public void actualizarDisponibilidadProducto(int idProducto, boolean disponible) {
        }

        @Override
        public Optional<String> obtenerImagenUrlProducto(int idProducto) {
            return Optional.empty();
        }

        @Override
        public EstadoMesasSnapshot obtenerEstadoMesas() {
            return new EstadoMesasSnapshot(Map.of(), Map.of());
        }

        @Override
        public ResultadoCreacionPedido crearPedidoOIdempotente(int idUsuario, String numeroMesa,
                String uuidLocal, List<ItemSolicitudPedido> items) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PedidosActivosSnapshot listarPedidosActivosConDetalles() {
            return new PedidosActivosSnapshot(List.of(), Map.of());
        }

        @Override
        public Optional<PedidoConDetalles> buscarPedidoPorUuid(String uuid) {
            return Optional.empty();
        }

        @Override
        public void actualizarEstadoPedido(int idPedido, String nuevoEstado) {
        }

        @Override
        public EstadoCajaSnapshot consultarEstadoCaja() {
            Caja c = new Caja();
            c.setIdCaja(1);
            c.setNombreCaja("Caja Exacta");
            c.setIdUsuarioApertura(2);
            c.setMontoApertura(new BigDecimal("100.00"));
            c.setEstado("ABIERTA");
            return new EstadoCajaSnapshot(true, c, new BigDecimal("12345.67"),
                    new BigDecimal("0.30"), new BigDecimal("12445.37"));
        }

        @Override
        public int abrirTurnoCaja(int idUsuario, String nombreCaja, BigDecimal montoInicial) {
            lastMontoInicial.set(montoInicial);
            return 5;
        }

        @Override
        public ResultadoCierreCaja cerrarTurnoCaja(int idUsuario, int idCajaSolicitado, BigDecimal contado) {
            lastMontoCierre.set(contado);
            return new ResultadoCierreCaja(5, new BigDecimal("12345.67"), contado, BigDecimal.ZERO);
        }

        @Override
        public ResultadoCobroCaja cobrarEnCaja(SolicitudCobroCaja solicitud) {
            lastSolicitudCobro.set(solicitud);
            Venta v = new Venta(10, solicitud.idPedido(), 5, solicitud.idUsuario(), null,
                    new BigDecimal("16.94"), new BigDecimal("3.05"), new BigDecimal("19.99"),
                    solicitud.medioPago(), solicitud.montoRecibidoOpt(), new BigDecimal("0.30"));
            return new ResultadoCobroCaja(v, solicitud.idPedido(), "01", solicitud.tipoComprobante(),
                    "B001-000001", solicitud.medioPago(), solicitud.montoRecibidoOpt(), new BigDecimal("0.30"), true);
        }
    }
}
