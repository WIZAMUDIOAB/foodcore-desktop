package com.foodcore.api;

import com.foodcore.api.ReportesController.RangoDia;
import com.foodcore.dao.ReporteDAO;
import com.foodcore.model.ResumenKpi;
import com.foodcore.model.dto.DashboardDiaKpiDTO;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.DashboardVentaRecienteDTO;
import io.javalin.http.Context;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias determinísticas del cálculo de límites diarios en {@code America/Lima}
 * para el dashboard gerencial en {@link ReportesController}.
 */
class ReportesControllerRangoDiaTest {

    @Test
    @DisplayName("A las 2026-11-26T00:33:00Z (19:33 Lima), el día activo es 2026-11-25 y no el día UTC")
    void rangoDiaEnUtcMedianochePerteneceAlDiaLima() {
        Clock clockUtcNocheLima = Clock.fixed(Instant.parse("2026-11-26T00:33:00Z"), ZoneOffset.UTC);

        RangoDia rango = ReportesController.calcularRangoDiaLima(clockUtcNocheLima);

        LocalDateTime esperadoInicio = LocalDateTime.of(2026, 11, 25, 0, 0, 0);
        LocalDateTime esperadoFin = LocalDateTime.of(2026, 11, 26, 0, 0, 0);
        assertEquals(esperadoInicio, rango.inicio());
        assertEquals(esperadoFin, rango.finExclusivo());
        assertEquals(Timestamp.valueOf(esperadoInicio), rango.inicioTimestamp());
        assertEquals(Timestamp.valueOf(esperadoFin), rango.finExclusivoTimestamp());

        ReportesController controller = new ReportesController(new ApiState(), null, clockUtcNocheLima);
        assertNotNull(controller);
    }

    @Test
    @DisplayName("Respeta fronteras exactas de medianoche America/Lima (04:59:59Z vs 05:00:00Z) y clock nulo")
    void rangoDiaFronterasMedianocheLimaYClockNulo() {
        Clock antesDeMedianocheLima = Clock.fixed(Instant.parse("2026-11-26T04:59:59Z"), ZoneOffset.UTC);
        RangoDia rangoAntes = ReportesController.calcularRangoDiaLima(antesDeMedianocheLima);
        assertEquals(LocalDateTime.of(2026, 11, 25, 0, 0, 0), rangoAntes.inicio());
        assertEquals(LocalDateTime.of(2026, 11, 26, 0, 0, 0), rangoAntes.finExclusivo());

        Clock medianocheLima = Clock.fixed(Instant.parse("2026-11-26T05:00:00Z"), ZoneOffset.UTC);
        RangoDia rangoMedianoche = ReportesController.calcularRangoDiaLima(medianocheLima);
        assertEquals(LocalDateTime.of(2026, 11, 26, 0, 0, 0), rangoMedianoche.inicio());
        assertEquals(LocalDateTime.of(2026, 11, 27, 0, 0, 0), rangoMedianoche.finExclusivo());

        RangoDia rangoSistema = ReportesController.calcularRangoDiaLima(null);
        assertEquals(rangoSistema.inicio().plusDays(1), rangoSistema.finExclusivo());
    }

    @Test
    @DisplayName("Serializa KPIs, por hora, top platos y recientes con BigDecimal exacto y sin SQL directo")
    void serializaDashboardConBigDecimalExactoYDelegacionDao() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-11-26T15:00:00Z"), ZoneOffset.UTC);
        BigDecimal sumDecimal = new BigDecimal("0.10").add(new BigDecimal("0.20"));
        Connection conn = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);

        ReporteDAO daoStub = new ReporteDAO() {
            @Override
            public Map<String, BigDecimal> obtenerVentasUltimosDias(Connection c, int dias) {
                return Map.of();
            }

            @Override
            public Map<String, Integer> obtenerPlatosBajaRotacion(Connection c, int limite) {
                return Map.of();
            }

            @Override
            public Map<String, BigDecimal> obtenerVentasPorMetodoPago(Connection c, int dias) {
                return Map.of();
            }

            @Override
            public ResumenKpi obtenerResumenKpi(Connection c, int dias) {
                return new ResumenKpi();
            }

            @Override
            public DashboardDiaKpiDTO obtenerKpisDia(Connection c, LocalDateTime ini, LocalDateTime fin) {
                return new DashboardDiaKpiDTO(
                        new BigDecimal("12345.67"), 3, new BigDecimal("19.99"), "Ceviche", 9, 4, 15);
            }

            @Override
            public Map<String, BigDecimal> obtenerVentasPorHoraDia(
                    Connection c, LocalDateTime ini, LocalDateTime fin) {
                return Map.of("10:00", sumDecimal);
            }

            @Override
            public List<DashboardTopPlatoDTO> obtenerTopPlatosDia(
                    Connection c, LocalDateTime ini, LocalDateTime fin) {
                return List.of(new DashboardTopPlatoDTO(7, "Lomo Saltado", 5, new BigDecimal("19.99")));
            }

            @Override
            public List<DashboardVentaRecienteDTO> obtenerVentasRecientesDia(
                    Connection c, LocalDateTime ini, LocalDateTime fin) {
                return List.of(new DashboardVentaRecienteDTO(
                        11, "B001-000011", "BOLETA", sumDecimal, "YAPE", "2026-11-26T10:00:00", "mozo"));
            }
        };

        ApiState state = new ApiState();
        ReportesController controller = new ReportesController(state, null, clock, daoStub, () -> conn);

        AtomicReference<String> bodyRef = new AtomicReference<>();
        Context ctx = (Context) Proxy.newProxyInstance(
                Context.class.getClassLoader(),
                new Class<?>[]{Context.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "status", "contentType" -> proxy;
                    case "result" -> {
                        if (args != null && args.length == 1 && args[0] instanceof String s) {
                            bodyRef.set(s);
                        }
                        yield proxy;
                    }
                    default -> null;
                });

        controller.handleDashboardKpis(ctx);
        assertEquals(new BigDecimal("12345.67"), state.mapper.readTree(bodyRef.get()).get("ventas_dia").decimalValue());
        assertEquals(new BigDecimal("19.99"), state.mapper.readTree(bodyRef.get()).get("ticket_promedio").decimalValue());

        controller.handleDashboardVentasPorHora(ctx);
        assertEquals(0, new BigDecimal("0.30").compareTo(
                state.mapper.readTree(bodyRef.get()).get(0).get("monto").decimalValue()));

        controller.handleDashboardTopPlatos(ctx);
        assertEquals(new BigDecimal("19.99"),
                state.mapper.readTree(bodyRef.get()).get(0).get("ingresos").decimalValue());

        controller.handleDashboardVentasRecientes(ctx);
        assertEquals(0, new BigDecimal("0.30").compareTo(
                state.mapper.readTree(bodyRef.get()).get(0).get("total").decimalValue()));

        String source = Files.readString(Path.of("src/main/java/com/foodcore/api/ReportesController.java"));
        assertFalse(source.contains("PreparedStatement"));
        assertFalse(source.contains("ResultSet"));
        assertFalse(source.contains(".doubleValue()"));
        assertTrue(source.contains("ReporteDAO"));
    }
}
