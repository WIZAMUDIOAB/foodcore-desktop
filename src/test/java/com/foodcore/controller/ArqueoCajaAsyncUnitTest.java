package com.foodcore.controller;

import com.foodcore.model.Caja;
import com.foodcore.model.CategoriaGasto;
import com.foodcore.model.InsumoCriticoTurno;
import com.foodcore.model.MovimientoCaja;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.ResultadoCierreConActa;
import com.foodcore.security.SesionManager;
import com.foodcore.service.CajaService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica ejecución asíncrona fuera de FXAT y guardas contra doble envío en
 * {@link ArqueoCajaController} (apertura de turno y registro de gasto operativo, PR-10 / F-CONC-007).
 */
class ArqueoCajaAsyncUnitTest {

    @BeforeAll
    static void iniciarFx() throws Exception {
        JavaFxTestSupport.iniciarToolkit();
    }

    @AfterEach
    void limpiarSesion() {
        SesionManager.cerrarSesion();
    }

    @Test
    @DisplayName("PR-10: Apertura de caja y modal de gasto operan fuera de FXAT y bloquean doble envío")
    void aperturaYGastoEjecutanFueraDeFxatYEvitanDobleEnvio() throws Exception {
        Usuario cajero = new Usuario();
        cajero.setIdUsuario(2);
        cajero.setUsername("cajero");
        SesionManager.setUsuarioActual(cajero);

        CountDownLatch aperturaInFlight = new CountDownLatch(1);
        CountDownLatch liberarApertura = new CountDownLatch(1);
        CountDownLatch gastoInFlight = new CountDownLatch(1);
        CountDownLatch liberarGasto = new CountDownLatch(1);

        AtomicInteger abrirCalls = new AtomicInteger();
        AtomicInteger categoriasCalls = new AtomicInteger();
        AtomicInteger gastoCalls = new AtomicInteger();
        AtomicBoolean abrirEnFxat = new AtomicBoolean(true);
        AtomicBoolean catEnFxat = new AtomicBoolean(true);
        AtomicBoolean gastoEnFxat = new AtomicBoolean(true);
        AtomicBoolean devolverCategoriaModal = new AtomicBoolean(false);
        AtomicReference<Optional<Caja>> cajaEstado = new AtomicReference<>(Optional.empty());

        Caja cajaActiva = new Caja(7, 2, "Caja Principal", new BigDecimal("150.00"), "ABIERTA");
        CategoriaGasto cat = new CategoriaGasto(1, "SER", "Servicios", "Pago servicios", true);

        CajaService fakeService = new CajaService() {
            @Override
            public Optional<Caja> obtenerCajaActiva() {
                return cajaEstado.get();
            }

            @Override
            public int abrirTurnoCaja(int idUsuario, String nombreCaja, BigDecimal montoInicial) {
                abrirEnFxat.set(Platform.isFxApplicationThread());
                abrirCalls.incrementAndGet();
                aperturaInFlight.countDown();
                try {
                    liberarApertura.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                cajaEstado.set(Optional.of(cajaActiva));
                return 7;
            }

            @Override
            public void registrarGastoOperativo(int idCaja, int idUsuario, BigDecimal monto, String concepto) {
            }

            @Override
            public void registrarGastoOperativo(int idCaja, int idUsuario, BigDecimal monto,
                                                String concepto, Integer idCategoriaGasto) {
                gastoEnFxat.set(Platform.isFxApplicationThread());
                gastoCalls.incrementAndGet();
                gastoInFlight.countDown();
                try {
                    liberarGasto.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }

            @Override
            public List<CategoriaGasto> listarCategoriasGastoActivas() {
                if (!devolverCategoriaModal.get()) {
                    return List.of();
                }
                catEnFxat.set(Platform.isFxApplicationThread());
                categoriasCalls.incrementAndGet();
                return List.of(cat);
            }

            @Override
            public List<MovimientoCaja> listarGastosTurno(int idCaja) {
                return List.of();
            }

            @Override
            public BigDecimal calcularVentasTurno(int idCaja) {
                return BigDecimal.ZERO;
            }

            @Override
            public BigDecimal calcularGastosTurno(int idCaja) {
                return BigDecimal.ZERO;
            }

            @Override
            public Map<String, Object[]> obtenerResumenVentasCierreZ(int idCaja) {
                return Map.of();
            }

            @Override
            public Map<String, BigDecimal> obtenerTotalesCierreZ(int idCaja) {
                return Map.of();
            }

            @Override
            public List<InsumoCriticoTurno> obtenerInsumosCriticosTurno() {
                return List.of();
            }

            @Override
            public List<InsumoCriticoTurno> obtenerInsumosCriticosTurno(Connection conn) {
                return List.of();
            }

            @Override
            public void cerrarTurnoCaja(int idCaja, int idUsuarioCierre, BigDecimal efectivoFisicoContado) {
            }

            @Override
            public ResultadoCierreConActa cerrarTurnoConActaPdf(int idCaja, int idUsuarioCierre,
                                                              BigDecimal efectivoFisicoContado,
                                                              String responsableSalida,
                                                              String responsableEntrada,
                                                              File archivoActaPdf) {
                return null;
            }
        };

        AtomicReference<ArqueoCajaController> ctrlRef = new AtomicReference<>();
        Button triggerAbrir = new Button("Abrir");
        try {
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                try {
                    FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/ArqueoCajaView.fxml"));
                    loader.setControllerFactory(type -> new ArqueoCajaController(fakeService));
                    Parent root = loader.load();
                    new Scene(root, 1024, 720);
                    ctrlRef.set(loader.getController());
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });

            ArqueoCajaController ctrl = ctrlRef.get();
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                ctrl.getTxtAperturaNombre().setText("Caja Principal");
                ctrl.getTxtAperturaMonto().setText("150.00");
                ActionEvent ev = new ActionEvent(triggerAbrir, triggerAbrir);
                ctrl.handleAbrirTurnoCaja(ev);
                ctrl.handleAbrirTurnoCaja(ev);
            });

            assertTrue(aperturaInFlight.await(5, TimeUnit.SECONDS));
            JavaFxTestSupport.runOnFxThreadAndWait(() -> assertTrue(triggerAbrir.isDisabled()));
            assertEquals(1, abrirCalls.get(), "Doble clic en abrir turno debe ejecutarse 1 sola vez");
            assertFalse(abrirEnFxat.get(), "abrirTurnoCaja debe ejecutarse fuera de FXAT");

            liberarApertura.countDown();
            JavaFxTestSupport.awaitCondition(
                    () -> !triggerAbrir.isDisabled(),
                    5L,
                    "Debe rehabilitar botón tras abrir turno");

            devolverCategoriaModal.set(true);
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                ctrl.setCajaActualParaPruebas(cajaActiva);
                ctrl.handleAbrirModalGasto(null);
            });

            JavaFxTestSupport.awaitCondition(
                    () -> ctrl.getRootCajaStack().lookup("#btnConfirmarRegistroGasto") != null,
                    5L,
                    "Debe abrir el modal de registro de gasto tras cargar categorías fuera de FXAT");
            assertTrue(categoriasCalls.get() >= 1);
            assertFalse(catEnFxat.get(), "listarCategoriasGastoActivas debe ejecutarse fuera de FXAT");

            AtomicReference<Button> btnGuardarRef = new AtomicReference<>();
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<CategoriaGasto> cb = (ComboBox<CategoriaGasto>) ctrl.getRootCajaStack().lookup("#cbCategoriaGasto");
                TextField txtMonto = (TextField) ctrl.getRootCajaStack().lookup("#txtMontoGasto");
                TextField txtConcepto = (TextField) ctrl.getRootCajaStack().lookup("#txtConceptoGasto");
                Button btnGuardar = (Button) ctrl.getRootCajaStack().lookup("#btnConfirmarRegistroGasto");
                assertNotNull(cb);
                assertNotNull(txtMonto);
                assertNotNull(txtConcepto);
                assertNotNull(btnGuardar);
                cb.setValue(cat);
                txtMonto.setText("45.00");
                txtConcepto.setText("Recibo agua");
                btnGuardarRef.set(btnGuardar);
                btnGuardar.fire();
                btnGuardar.fire();
            });

            assertTrue(gastoInFlight.await(5, TimeUnit.SECONDS));
            JavaFxTestSupport.runOnFxThreadAndWait(() -> assertTrue(btnGuardarRef.get().isDisabled()));
            assertEquals(1, gastoCalls.get(), "Doble clic en registrar egreso debe ejecutarse 1 sola vez");
            assertFalse(gastoEnFxat.get(), "registrarGastoOperativo debe ejecutarse fuera de FXAT");

            liberarGasto.countDown();
            JavaFxTestSupport.awaitCondition(
                    () -> ctrl.getRootCajaStack().lookup("#btnConfirmarRegistroGasto") == null,
                    5L,
                    "El modal debe cerrarse tras confirmar el gasto operativo");
        } finally {
            liberarApertura.countDown();
            liberarGasto.countDown();
        }
    }
}
