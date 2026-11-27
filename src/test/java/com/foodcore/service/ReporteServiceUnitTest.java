package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.FinanzasBiDAO;
import com.foodcore.dao.ReporteDAO;
import com.foodcore.model.AlertaVencimiento;
import com.foodcore.model.ComparativaPeriodos;
import com.foodcore.model.ResumenDashboard;
import com.foodcore.model.ResumenKpi;
import com.foodcore.model.ResumenSeguridadHoy;
import com.foodcore.model.ResultadoReporteAvanzado;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.RentabilidadProductoRawDTO;
import com.foodcore.model.dto.ReporteAvanzadoFilaRawDTO;
import com.foodcore.model.dto.VencimientoPersonalRawDTO;
import com.foodcore.model.dto.VentaMozoResumenDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReporteServiceUnitTest {

    private static final LocalDate FECHA_BASE = LocalDate.of(2026, 11, 20);

    @AfterEach
    void limpiarPropiedadDemo() {
        System.clearProperty("foodcore.demoFallback");
    }

    @Test
    @DisplayName("Delega KPIs simples, dashboard gerencial y alertas de vencimiento 30 días sin SQL en servicio")
    void delegaDashboardYAggregadosEnBigDecimal() throws Exception {
        ReporteDAO reporteDao = crearReporteDaoStub(false);
        FinanzasBiDAO finanzasBiDao = crearFinanzasBiDaoStub();
        AuditoriaDAO auditoriaDao = crearAuditoriaDaoStub();
        Connection connStub = crearConexionDummy();

        ReporteService service = new ReporteService(reporteDao, finanzasBiDao, auditoriaDao, () -> connStub);

        assertEquals(new BigDecimal("125.50"), service.getVentasUltimos7Dias().get("2026-11-20"));
        assertEquals(2, service.getRankingPlatosBajaRotacion(5).get("Sopa"));
        assertEquals(new BigDecimal("80.00"), service.getVentasPorMetodoPago(7).get("EFECTIVO"));
        assertEquals(new BigDecimal("42.00"), service.getResumenKpi(7).getTicketPromedio());

        ResumenDashboard dashboard = service.consultarResumenDashboard(FECHA_BASE);
        assertEquals(new BigDecimal("350.00"), dashboard.ventasDia());
        assertEquals(7, dashboard.numTransacciones());
        assertEquals(new BigDecimal("50.00"), dashboard.ticketPromedio());
        assertEquals("Lomo Saltado", dashboard.platoTop());
        assertEquals(14, dashboard.platoTopUnidades());
        assertEquals(1, dashboard.filasMozo().size());
        assertEquals("mozo1 (MOZO)", dashboard.filasMozo().get(0).usuario());
        assertEquals("S/ 210.00", dashboard.filasMozo().get(0).ventasTotales());
        assertEquals(2, dashboard.filasRentabilidad().size());
        assertEquals("S/ 12.00", dashboard.filasRentabilidad().get(0).costoReceta());
        // Segundo producto sin receta ni costo estimado aplica 38% de 100.00 = 38.00 (62.0% margen)
        assertEquals("S/ 38.00", dashboard.filasRentabilidad().get(1).costoReceta());
        assertEquals("62.0%", dashboard.filasRentabilidad().get(1).margenPorcentaje());

        // Alertas: solo incluye las comprendidas entre 0 y 30 días, ordenadas por cercanía
        List<AlertaVencimiento> alertas = dashboard.alertasVencimiento();
        assertEquals(2, alertas.size());
        assertEquals("Carnet Vence Pronto", alertas.get(0).documento());
        assertEquals(5L, alertas.get(0).diasRestantes());
        assertEquals("Contrato Próximo", alertas.get(1).documento());
        assertEquals(20L, alertas.get(1).diasRestantes());
    }

    @Test
    @DisplayName("consultarAnalisisAvanzado cubre las 5 categorías y restringe demoFallback a la propiedad del sistema")
    void analisisAvanzadoCincoCategoriasYDemoFallback() {
        System.clearProperty("foodcore.demoFallback");
        Connection connStub = crearConexionDummy();
        ReporteService service = new ReporteService(
                crearReporteDaoStub(false), crearFinanzasBiDaoStub(), crearAuditoriaDaoStub(), () -> connStub);

        ResultadoReporteAvanzado medioPago = service.consultarAnalisisAvanzado(
                "Ventas por Medio de Pago", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertEquals(new BigDecimal("150.00"), medioPago.montoTotal());
        assertEquals(12, medioPago.cantidadTotal());
        assertEquals("EFECTIVO", medioPago.topItem());
        assertEquals(new BigDecimal("100.00"), medioPago.topValor());
        assertEquals("66.7%", medioPago.filas().get(0)[4]);

        ResultadoReporteAvanzado mozo = service.consultarAnalisisAvanzado(
                "Ventas por Mozo / Operador", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertTrue(mozo.filas().get(0)[1].endsWith(" pedidos"));

        ResultadoReporteAvanzado producto = service.consultarAnalisisAvanzado(
                "Ventas por Producto", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertTrue(producto.filas().get(0)[1].endsWith(" und"));

        ResultadoReporteAvanzado proveedor = service.consultarAnalisisAvanzado(
                "Compras por Proveedor", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertTrue(proveedor.filas().get(0)[1].endsWith(" facturas"));

        ResultadoReporteAvanzado carta = service.consultarAnalisisAvanzado(
                "Rentabilidad Carta", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertEquals("Margen Promedio", carta.topItem());
        assertEquals("S/ 28.00", carta.filas().get(0)[3]);

        // Con DAO vacío y sin propiedad demoFallback no inventa datos sintéticos
        ReporteService vacioService = new ReporteService(
                crearReporteDaoStub(true), crearFinanzasBiDaoStub(), crearAuditoriaDaoStub(), () -> connStub);
        ResultadoReporteAvanzado sinDemo = vacioService.consultarAnalisisAvanzado(
                "Ventas por Medio de Pago", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertTrue(sinDemo.filas().isEmpty());
        assertTrue(sinDemo.slices().isEmpty());

        System.setProperty("foodcore.demoFallback", "true");
        ResultadoReporteAvanzado conDemo = vacioService.consultarAnalisisAvanzado(
                "Ventas por Medio de Pago", FECHA_BASE.minusDays(7), FECHA_BASE);
        assertFalse(conDemo.filas().isEmpty());
        assertEquals(new BigDecimal("1200.00"), conDemo.montoTotal());
    }

    private static ReporteDAO crearReporteDaoStub(boolean vacio) {
        return (ReporteDAO) Proxy.newProxyInstance(
                ReporteDAO.class.getClassLoader(),
                new Class<?>[]{ReporteDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "obtenerVentasUltimosDias" -> vacio ? Map.of() : Map.of("2026-11-20", new BigDecimal("125.50"));
                    case "obtenerPlatosBajaRotacion" -> vacio ? Map.of() : Map.of("Sopa", 2);
                    case "obtenerVentasPorMetodoPago" -> vacio ? Map.of() : Map.of("EFECTIVO", new BigDecimal("80.00"));
                    case "obtenerResumenKpi" -> {
                        ResumenKpi kpi = new ResumenKpi();
                        kpi.setTicketPromedio(new BigDecimal("42.00"));
                        yield kpi;
                    }
                    case "contarTransaccionesCompletadas" -> 7;
                    case "obtenerTicketPromedioCompletadas" -> new BigDecimal("50.00");
                    case "obtenerPlatoTopGlobal" -> new DashboardTopPlatoDTO(1, "Lomo Saltado", 14, BigDecimal.ZERO);
                    case "obtenerVentasPorHoraGlobal" -> Map.of("13:00", new BigDecimal("350.00"));
                    case "listarVentasPorMozo" -> List.of(new VentaMozoResumenDTO(
                            "mozo1", "MOZO", 6, new BigDecimal("210.00"), new BigDecimal("35.00")));
                    case "listarRentabilidadProductos" -> List.of(
                            new RentabilidadProductoRawDTO(
                                    "Lomo Saltado", new BigDecimal("40.00"), BigDecimal.ZERO, new BigDecimal("12.00")),
                            new RentabilidadProductoRawDTO(
                                    "Parrilla", new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO));
                    case "listarVencimientosPersonal" -> List.of(
                            new VencimientoPersonalRawDTO("Ana", "MOZO", "Contrato Próximo", FECHA_BASE.plusDays(20)),
                            new VencimientoPersonalRawDTO("Luis", "COCINA", "Carnet Vence Pronto", FECHA_BASE.plusDays(5)),
                            new VencimientoPersonalRawDTO("Pedro", "CAJERO", "Vencido", FECHA_BASE.minusDays(1)),
                            new VencimientoPersonalRawDTO("Rosa", "ADMIN", "Lejano", FECHA_BASE.plusDays(45)));
                    case "consultarVentasPorMedioPagoRango" -> vacio ? List.of() : List.of(
                            new ReporteAvanzadoFilaRawDTO("EFECTIVO", 8, new BigDecimal("84.75"), new BigDecimal("100.00")),
                            new ReporteAvanzadoFilaRawDTO("TARJETA", 4, new BigDecimal("42.37"), new BigDecimal("50.00")));
                    case "consultarVentasPorMozoRango" -> vacio ? List.of() : List.of(
                            new ReporteAvanzadoFilaRawDTO("mozo1", 5, new BigDecimal("90.00"), new BigDecimal("106.20")));
                    case "consultarVentasPorProductoRango" -> vacio ? List.of() : List.of(
                            new ReporteAvanzadoFilaRawDTO("Ceviche", 10, new BigDecimal("30.00"), new BigDecimal("300.00")));
                    case "consultarComprasPorProveedorRango" -> vacio ? List.of() : List.of(
                            new ReporteAvanzadoFilaRawDTO("Dist. Sur", 2, new BigDecimal("400.00"), new BigDecimal("472.00")));
                    case "consultarRentabilidadCarta" -> vacio ? List.of() : List.of(
                            new ReporteAvanzadoFilaRawDTO("Lomo Saltado", 1, new BigDecimal("40.00"), new BigDecimal("12.00")));
                    default -> method.getReturnType() == int.class ? 0 : null;
                }
        );
    }

    private static FinanzasBiDAO crearFinanzasBiDaoStub() {
        return (FinanzasBiDAO) Proxy.newProxyInstance(
                FinanzasBiDAO.class.getClassLoader(),
                new Class<?>[]{FinanzasBiDAO.class},
                (proxy, method, args) -> {
                    if ("obtenerComparativaPeriodos".equals(method.getName())) {
                        return new ComparativaPeriodos(
                                FECHA_BASE,
                                new BigDecimal("350.00"), new BigDecimal("300.00"), new BigDecimal("16.7"),
                                new BigDecimal("2100.00"), new BigDecimal("2000.00"), new BigDecimal("5.0"));
                    }
                    return null;
                }
        );
    }

    private static AuditoriaDAO crearAuditoriaDaoStub() {
        return (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (proxy, method, args) -> {
                    if ("obtenerResumenSeguridadHoy".equals(method.getName())) {
                        return ResumenSeguridadHoy.normal();
                    }
                    return method.getReturnType() == int.class ? 0 : null;
                }
        );
    }

    private static Connection crearConexionDummy() {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> m.getReturnType() == boolean.class ? false : null
        );
    }
}
