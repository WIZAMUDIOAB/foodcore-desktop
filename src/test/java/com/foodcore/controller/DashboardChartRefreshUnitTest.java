package com.foodcore.controller;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.FinanzasBiDAO;
import com.foodcore.dao.ReporteDAO;
import com.foodcore.model.ComparativaPeriodos;
import com.foodcore.model.ResumenDashboard;
import com.foodcore.model.ResumenSeguridadHoy;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.service.ReporteService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardChartRefreshUnitTest {

    private static final LocalDate FECHA_FIJA = LocalDate.of(2026, 11, 28);

    @BeforeAll
    static void iniciarFx() throws Exception {
        JavaFxTestSupport.iniciarToolkit();
    }

    @Test
    @DisplayName("Múltiples refrescos con ventas en cero mantienen eje Y acotado sin escalar a miles de millones")
    void multiplesRefrescosSinVentasNoEscalanEjeY() throws Exception {
        ReporteService emptyService = crearReporteServiceStub(Map.of(), BigDecimal.ZERO, 0);
        AtomicReference<DashboardController> ctrlRef = new AtomicReference<>();

        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/DashboardView.fxml"));
                loader.setControllerFactory(type -> new DashboardController(emptyService));
                Parent root = loader.load();
                new Scene(root, 1200, 760);
                ctrlRef.set(loader.getController());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });

        DashboardController ctrl = ctrlRef.get();
        for (int i = 0; i < 10; i++) {
            ctrl.cargarMetricasDashboardSincrono();
        }

        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            AreaChart<String, Number> chart = ctrl.getAreaChartVentas();
            NumberAxis yAxis = (NumberAxis) chart.getYAxis();
            assertFalse(yAxis.isAutoRanging());
            assertEquals(0.0, yAxis.getLowerBound(), 0.001);
            assertEquals(100.0, yAxis.getUpperBound(), 0.001);
            assertTrue(chart.getData().isEmpty());
            assertEquals("S/ 0.00", ctrl.getLblKpiVentasDia().getText());
        });
    }

    @Test
    @DisplayName("Múltiples refrescos con ventas reales reemplazan serie sin acumular ni inflar valores")
    void multiplesRefrescosConVentasReemplazanSerieSinAcumular() throws Exception {
        Map<String, BigDecimal> ventasHora = new LinkedHashMap<>();
        ventasHora.put("12:00", new BigDecimal("120.00"));
        ventasHora.put("13:00", new BigDecimal("250.00"));
        ReporteService service = crearReporteServiceStub(ventasHora, new BigDecimal("370.00"), 5);
        AtomicReference<DashboardController> ctrlRef = new AtomicReference<>();

        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/DashboardView.fxml"));
                loader.setControllerFactory(type -> new DashboardController(service));
                Parent root = loader.load();
                new Scene(root, 1200, 760);
                ctrlRef.set(loader.getController());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });

        DashboardController ctrl = ctrlRef.get();
        for (int i = 0; i < 6; i++) {
            ctrl.cargarMetricasDashboardSincrono();
        }

        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            AreaChart<String, Number> chart = ctrl.getAreaChartVentas();
            NumberAxis yAxis = (NumberAxis) chart.getYAxis();
            assertEquals(1, chart.getData().size());
            XYChart.Series<String, Number> serie = chart.getData().get(0);
            assertEquals(2, serie.getData().size());
            assertEquals(new BigDecimal("120.00"), serie.getData().get(0).getYValue());
            assertEquals(new BigDecimal("250.00"), serie.getData().get(1).getYValue());
            assertEquals(300.0, yAxis.getUpperBound(), 0.001);
        });
    }

    @Test
    @DisplayName("Cálculo de límite superior de eje Y produce cotas limpias y acotadas")
    void calculaLimiteSuperiorEjeY() {
        assertEquals(100.0, DashboardController.calcularLimiteSuperiorEjeY(BigDecimal.ZERO), 0.001);
        assertEquals(10.0, DashboardController.calcularLimiteSuperiorEjeY(new BigDecimal("5.00")), 0.001);
        assertEquals(200.0, DashboardController.calcularLimiteSuperiorEjeY(new BigDecimal("120.00")), 0.001);
        assertEquals(300.0, DashboardController.calcularLimiteSuperiorEjeY(new BigDecimal("250.00")), 0.001);
        assertEquals(2000.0, DashboardController.calcularLimiteSuperiorEjeY(new BigDecimal("1250.00")), 0.001);
    }

    private static ReporteService crearReporteServiceStub(
            Map<String, BigDecimal> ventasPorHora, BigDecimal totalDia, int txCount) {
        ReporteDAO reporteDao = (ReporteDAO) Proxy.newProxyInstance(
                ReporteDAO.class.getClassLoader(),
                new Class<?>[]{ReporteDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "contarTransaccionesCompletadas" -> txCount;
                    case "obtenerTicketPromedioCompletadas" ->
                            txCount > 0 ? new BigDecimal("74.00") : new BigDecimal("0.00");
                    case "obtenerPlatoTopGlobal" ->
                            new DashboardTopPlatoDTO(0, "Sin ventas registradas", 0, BigDecimal.ZERO);
                    case "obtenerVentasPorHoraGlobal" -> ventasPorHora;
                    case "listarVentasPorMozo", "listarRentabilidadProductos", "listarVencimientosPersonal" -> List.of();
                    default -> m.getReturnType() == int.class ? 0 : null;
                });
        FinanzasBiDAO biDao = (FinanzasBiDAO) Proxy.newProxyInstance(
                FinanzasBiDAO.class.getClassLoader(),
                new Class<?>[]{FinanzasBiDAO.class},
                (p, m, a) -> new ComparativaPeriodos(
                        FECHA_FIJA,
                        totalDia.setScale(2), new BigDecimal("0.00"), new BigDecimal("0.0"),
                        totalDia.setScale(2), new BigDecimal("0.00"), new BigDecimal("0.0")));
        AuditoriaDAO audDao = (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (p, m, a) -> ResumenSeguridadHoy.normal());
        Connection connDummy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);

        return new ReporteService(reporteDao, biDao, audDao, () -> connDummy) {
            @Override
            public ResumenDashboard consultarResumenDashboard(LocalDate fechaReferencia) {
                return super.consultarResumenDashboard(FECHA_FIJA);
            }
        };
    }
}
