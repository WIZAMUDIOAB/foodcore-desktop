package com.foodcore.api;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.foodcore.dao.ReporteDAO;
import com.foodcore.dao.impl.ReporteDAOImpl;
import com.foodcore.model.dto.DashboardDiaKpiDTO;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.DashboardVentaRecienteDTO;
import com.foodcore.service.MenuQrService;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.util.ConexionBD;
import io.javalin.http.Context;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador Javalin para el Dashboard Ejecutivo del Dueño y reportes gerenciales (v5.7.1 Hardening):
 * filtros diarios SARGable por fecha actual, unión real con {@code comprobante_pago}
 * y datos demo estrictamente acotados a {@code -Dfoodcore.demoFallback=true}.
 */
public class ReportesController {

    private static final Logger LOGGER = Logger.getLogger(ReportesController.class.getName());
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");

    private final ApiState state;
    private final MenuQrService menuQrService;
    private final Clock clock;
    private final ReporteDAO reporteDAO;
    private final JdbcTransactionManager.ConnectionSupplier connectionSupplier;

    record RangoDia(LocalDateTime inicio, LocalDateTime finExclusivo) {
        Timestamp inicioTimestamp() {
            return Timestamp.valueOf(inicio);
        }

        Timestamp finExclusivoTimestamp() {
            return Timestamp.valueOf(finExclusivo);
        }
    }

    public ReportesController(ApiState state) {
        this(state, new MenuQrService(), Clock.system(ZONA_LIMA), new ReporteDAOImpl(), ConexionBD::getConnection);
    }

    public ReportesController(ApiState state, MenuQrService menuQrService) {
        this(state, menuQrService, Clock.system(ZONA_LIMA), new ReporteDAOImpl(), ConexionBD::getConnection);
    }

    ReportesController(ApiState state, MenuQrService menuQrService, Clock clock) {
        this(state, menuQrService, clock, new ReporteDAOImpl(), ConexionBD::getConnection);
    }

    ReportesController(ApiState state,
                       MenuQrService menuQrService,
                       Clock clock,
                       ReporteDAO reporteDAO,
                       JdbcTransactionManager.ConnectionSupplier connectionSupplier) {
        this.state = state;
        this.menuQrService = menuQrService != null ? menuQrService : new MenuQrService();
        this.clock = clock != null ? clock : Clock.system(ZONA_LIMA);
        this.reporteDAO = reporteDAO != null ? reporteDAO : new ReporteDAOImpl();
        this.connectionSupplier = connectionSupplier != null ? connectionSupplier : ConexionBD::getConnection;
    }

    static RangoDia calcularRangoDiaLima(Clock reloj) {
        Clock clockEfectivo = reloj != null ? reloj : Clock.system(ZONA_LIMA);
        LocalDate hoyLima = LocalDate.now(clockEfectivo.withZone(ZONA_LIMA));
        return new RangoDia(hoyLima.atStartOfDay(), hoyLima.plusDays(1).atStartOfDay());
    }

    public void handleDashboardKpis(Context ctx) {
        BigDecimal totalVentas = normalizarMoneda(BigDecimal.ZERO);
        int transacciones = 0;
        BigDecimal ticketPromedio = normalizarMoneda(BigDecimal.ZERO);
        String platoTop = "";
        int platoTopCant = 0;
        int mesasOcupadas = 0;
        int mesasTotales = 12;
        boolean bdConsultada = false;
        BigDecimal variacionVentasPct = null;
        BigDecimal variacionTicketPct = null;
        RangoDia rango = calcularRangoDiaLima(clock);

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                bdConsultada = true;
                DashboardDiaKpiDTO dto = reporteDAO.obtenerKpisDia(conn, rango.inicio(), rango.finExclusivo());
                if (dto != null) {
                    totalVentas = normalizarMoneda(dto.totalVentas());
                    transacciones = dto.transacciones();
                    ticketPromedio = normalizarMoneda(dto.ticketPromedio());
                    platoTop = dto.platoTop() != null ? dto.platoTop() : "";
                    platoTopCant = dto.platoTopUnidades();
                    mesasOcupadas = dto.mesasOcupadas();
                    mesasTotales = dto.mesasTotales() > 0 ? dto.mesasTotales() : 12;
                }
                DashboardDiaKpiDTO dtoAyer = reporteDAO.obtenerKpisDia(
                        conn, rango.inicio().minusDays(1), rango.inicio());
                if (dtoAyer != null) {
                    variacionVentasPct = calcularVariacionPct(totalVentas, dtoAyer.totalVentas());
                    variacionTicketPct = calcularVariacionPct(ticketPromedio, dtoAyer.ticketPromedio());
                }
            }
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.FINE, "Aviso consultando KPIs del día en BD", e);
        }

        if (!bdConsultada && ApiState.isDemoFallbackEnabled()) {
            totalVentas = new BigDecimal("450.00");
            transacciones = 6;
            ticketPromedio = new BigDecimal("75.00");
            platoTop = "Hamburguesa Royal Doble";
            platoTopCant = 14;
            mesasOcupadas = 2;
        }

        ObjectNode resp = state.mapper.createObjectNode();
        resp.put("ventas_dia", normalizarMoneda(totalVentas));
        resp.put("transacciones", transacciones);
        resp.put("ticket_promedio", normalizarMoneda(ticketPromedio));
        resp.put("plato_top", platoTop);
        resp.put("plato_top_unidades", platoTopCant);
        resp.put("mesas_ocupadas", mesasOcupadas);
        resp.put("mesas_totales", mesasTotales);
        resp.put("mesas_libres", Math.max(0, mesasTotales - mesasOcupadas));
        if (variacionVentasPct != null) {
            resp.put("variacion_ventas_pct", variacionVentasPct);
        } else {
            resp.putNull("variacion_ventas_pct");
        }
        if (variacionTicketPct != null) {
            resp.put("variacion_ticket_pct", variacionTicketPct);
        } else {
            resp.putNull("variacion_ticket_pct");
        }

        ctx.status(200).contentType("application/json; charset=UTF-8").result(resp.toString());
    }

    private static BigDecimal calcularVariacionPct(BigDecimal actual, BigDecimal anterior) {
        if (actual == null || anterior == null || anterior.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        return actual.subtract(anterior)
                .multiply(new BigDecimal("100"))
                .divide(anterior, 1, RoundingMode.HALF_UP);
    }

    public void handleDashboardVentasPorHora(Context ctx) {
        ArrayNode root = state.mapper.createArrayNode();
        Map<String, BigDecimal> ventasPorHora = new TreeMap<>();
        RangoDia rango = calcularRangoDiaLima(clock);

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                ventasPorHora.putAll(
                        reporteDAO.obtenerVentasPorHoraDia(conn, rango.inicio(), rango.finExclusivo()));
            }
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Aviso consultando ventas por hora en BD", e);
        }

        if (ventasPorHora.isEmpty() && ApiState.isDemoFallbackEnabled()) {
            ventasPorHora.put("12:00", new BigDecimal("180.00"));
            ventasPorHora.put("13:00", new BigDecimal("345.50"));
            ventasPorHora.put("14:00", new BigDecimal("490.00"));
            ventasPorHora.put("19:00", new BigDecimal("390.00"));
            ventasPorHora.put("20:00", new BigDecimal("620.00"));
        }

        for (Map.Entry<String, BigDecimal> entry : ventasPorHora.entrySet()) {
            ObjectNode h = root.addObject();
            h.put("hora", entry.getKey());
            h.put("monto", normalizarMoneda(entry.getValue()));
        }

        ctx.status(200).contentType("application/json; charset=UTF-8").result(root.toString());
    }

    public void handleDashboardTopPlatos(Context ctx) {
        ArrayNode root = state.mapper.createArrayNode();
        RangoDia rango = calcularRangoDiaLima(clock);

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                List<DashboardTopPlatoDTO> platos =
                        reporteDAO.obtenerTopPlatosDia(conn, rango.inicio(), rango.finExclusivo());
                for (DashboardTopPlatoDTO plato : platos) {
                    ObjectNode item = root.addObject();
                    item.put("id_producto", plato.idProducto());
                    item.put("nombre", plato.nombre());
                    item.put("unidades", plato.unidades());
                    item.put("ingresos", normalizarMoneda(plato.ingresos()));
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Aviso consultando top platos del día en BD", e);
        }

        if (root.isEmpty() && ApiState.isDemoFallbackEnabled()) {
            ObjectNode p1 = root.addObject();
            p1.put("id_producto", 1);
            p1.put("nombre", "Hamburguesa Royal Doble");
            p1.put("unidades", 14);
            p1.put("ingresos", new BigDecimal("343.00"));
        }

        ctx.status(200).contentType("application/json; charset=UTF-8").result(root.toString());
    }

    public void handleDashboardVentasRecientes(Context ctx) {
        ArrayNode root = state.mapper.createArrayNode();
        RangoDia rango = calcularRangoDiaLima(clock);

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                List<DashboardVentaRecienteDTO> ventas =
                        reporteDAO.obtenerVentasRecientesDia(conn, rango.inicio(), rango.finExclusivo());
                for (DashboardVentaRecienteDTO v : ventas) {
                    ObjectNode item = root.addObject();
                    item.put("id_venta", v.idVenta());
                    item.put("numero_comprobante", v.numeroComprobante());
                    item.put("tipo_comprobante", v.tipoComprobante());
                    item.put("total", normalizarMoneda(v.total()));
                    item.put("medio_pago", v.medioPago());
                    item.put("fecha_hora", v.fechaHora());
                    item.put("mozo", v.mozo());
                }
            }
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.FINE, "Aviso consultando ventas recientes en BD", e);
        }

        if (root.isEmpty() && ApiState.isDemoFallbackEnabled()) {
            ObjectNode demo = root.addObject();
            demo.put("id_venta", 101);
            demo.put("numero_comprobante", "B001-000101");
            demo.put("tipo_comprobante", "BOLETA");
            demo.put("total", new BigDecimal("62.50"));
            demo.put("medio_pago", "EFECTIVO");
            demo.put("fecha_hora", LocalDateTime.now(clock.withZone(ZONA_LIMA)).minusMinutes(12).toString());
            demo.put("mozo", "demo");
        }

        ctx.status(200).contentType("application/json; charset=UTF-8").result(root.toString());
    }

    private static BigDecimal normalizarMoneda(BigDecimal valor) {
        return valor != null
                ? valor.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Endpoint GET /api/public/menu-digital (y /api/menu-digital/view):
     * consulta MySQL en vivo y sirve el HTML dinámico del Menú Digital sin caché estático (v4.6.0 Fase 2).
     */
    public void handleMenuDigitalView(Context ctx) {
        ctx.header("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
        ctx.header("Pragma", "no-cache");
        ctx.header("Expires", "0");
        ctx.contentType("text/html; charset=utf-8");
        try {
            String htmlDinamico = menuQrService.construirMenuDigitalHtmlDinamico();
            ctx.status(200).result(htmlDinamico);
        } catch (IllegalStateException e) {
            LOGGER.log(Level.FINE, "BD no inicializada al servir menú digital; devolviendo plantilla vacía segura", e);
            ctx.status(200).result(
                    "<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"UTF-8\">"
                    + "<title>FOODCORE RESTOBAR &amp; GRILL</title></head>"
                    + "<body><h1>FOODCORE RESTOBAR &amp; GRILL</h1>"
                    + "<p>Carta gastronómica temporalmente sin conexión a base de datos.</p></body></html>"
            );
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Error al servir menú digital dinámico", e);
            ctx.status(500).result("Error interno al cargar menú digital");
        }
    }
}
