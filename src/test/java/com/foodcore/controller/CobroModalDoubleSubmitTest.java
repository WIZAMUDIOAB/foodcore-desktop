package com.foodcore.controller;

import com.foodcore.model.Cliente;
import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Usuario;
import com.foodcore.model.Venta;
import com.foodcore.model.dto.PagoSplit;
import com.foodcore.model.dto.ResultadoDevolucionParcial;
import com.foodcore.model.dto.ResultadoReimpresion;
import com.foodcore.model.dto.SubcuentaItems;
import com.foodcore.security.SesionManager;
import com.foodcore.security.SesionUsuario;
import com.foodcore.service.ClienteGestionService;
import com.foodcore.service.ImpresoraTermicaService;
import com.foodcore.service.VentaService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica guarda contra doble envío ({@code AtomicBoolean}) e invariante de
 * {@code idempotencyKey} estable por modal en {@link CobroModalController} (PR-11 / F-CONC-008).
 */
class CobroModalDoubleSubmitTest {

    @BeforeAll
    static void iniciarFx() throws Exception {
        JavaFxTestSupport.iniciarToolkit();
    }

    @AfterEach
    void limpiarSesion() {
        SesionManager.cerrarSesion();
    }

    @Test
    @DisplayName("PR-11: Bloquea doble clic en confirmar cobro y reutiliza la misma idempotencyKey en reintento")
    void bloqueaDobleEnvioYReutilizaIdempotencyKeyEnReintento() throws Exception {
        Usuario cajero = new Usuario();
        cajero.setIdUsuario(2);
        cajero.setUsername("cajero");
        SesionManager.setUsuarioActual(cajero);

        CountDownLatch primerEnvioEnCurso = new CountDownLatch(1);
        CountDownLatch liberarPrimerEnvio = new CountDownLatch(1);
        AtomicInteger llamadasRegistrar = new AtomicInteger();
        AtomicBoolean ejecutoEnFxat = new AtomicBoolean(true);
        List<String> keysRecibidas = new CopyOnWriteArrayList<>();

        VentaService fakeVentaService = new VentaService() {
            @Override
            public Venta registrarVenta(Venta venta, List<DetalleVenta> detalles, ComprobantePago comprobante)
                    throws SQLException {
                ejecutoEnFxat.set(Platform.isFxApplicationThread());
                int intento = llamadasRegistrar.incrementAndGet();
                keysRecibidas.add(venta.getIdempotencyKey());
                if (intento == 1) {
                    primerEnvioEnCurso.countDown();
                    try {
                        liberarPrimerEnvio.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                    throw new SQLException("Error transitorio simulado en primer intento", "08S01");
                }
                throw new SQLException("Error controlado en segundo intento para evitar alerta modal bloqueante", "08S01");
            }

            @Override
            public Venta procesarCobroVenta(Venta venta, List<DetalleVenta> detalles, ComprobantePago comprobante) {
                return venta;
            }

            @Override
            public BigDecimal calcularDescuentoAutorizado(BigDecimal totalBruto, BigDecimal valorDescuento,
                                                          boolean esPorcentaje, SesionUsuario sesion) {
                return BigDecimal.ZERO;
            }

            @Override
            public Venta registrarVentaConCreditoCorporativo(Venta venta, List<DetalleVenta> detalles,
                                                             ComprobantePago comprobante, String docCliente,
                                                             String nombreCliente) {
                return venta;
            }

            @Override
            public Venta registrarVentaDividida(Venta venta, List<DetalleVenta> detalles,
                                                ComprobantePago comprobante, List<PagoSplit> pagosDivididos) {
                return venta;
            }

            @Override
            public List<Venta> dividirCuentaPorItems(List<SubcuentaItems> subcuentas, int idUsuario) {
                return List.of();
            }

            @Override
            public void anularVenta(int idVenta, boolean platoYaPreparado, SesionUsuario sesion, String motivo) {
            }

            @Override
            public Usuario anularVentaConSupervisor(int idVenta, boolean platoYaPreparado,
                                                    SesionUsuario sesionCajero, String pinSupervisor, String motivo) {
                return null;
            }

            @Override
            public List<Venta> listarVentasHistorial(LocalDate desde, LocalDate hasta, String textoBusqueda) {
                return List.of();
            }

            @Override
            public List<DetalleVenta> listarDetallesVenta(int idVenta) {
                return List.of();
            }

            @Override
            public ResultadoDevolucionParcial devolverItemsParcial(int idVenta, List<Integer> idsDetalleADevolver,
                                                                   SesionUsuario sesion, String motivo) {
                return null;
            }

            @Override
            public ResultadoReimpresion reimprimirComprobante(int idVenta, SesionUsuario sesion,
                                                              ImpresoraTermicaService impresoraService) {
                return null;
            }
        };

        AtomicReference<CobroModalController> ctrlRef = new AtomicReference<>();
        Button triggerBtn = new Button("Confirmar Cobro");
        try {
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                try {
                    FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/CobroModalView.fxml"));
                    loader.setControllerFactory(type ->
                            new CobroModalController(fakeVentaService, new ClienteGestionService(null)));
                    Parent root = loader.load();
                    new Scene(root, 640, 580);
                    CobroModalController ctrl = loader.getController();
                    DetalleVenta item = new DetalleVenta(0, 0, 1, "Plato", 1,
                            new BigDecimal("25.00"), new BigDecimal("25.00"));
                    ctrl.initData(new BigDecimal("25.00"), "EFECTIVO", List.of(item), () -> { });
                    ctrl.getTxtMontoRecibido().setText("30.00");
                    ctrlRef.set(ctrl);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });

            CobroModalController ctrl = ctrlRef.get();
            String keyInicial = ctrl.getIdempotencyKeyModal();
            assertNotNull(keyInicial);
            assertFalse(keyInicial.isBlank());

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                ActionEvent ev = new ActionEvent(triggerBtn, triggerBtn);
                ctrl.handleConfirmarCobro(ev);
                ctrl.handleConfirmarCobro(ev);
            });

            assertTrue(primerEnvioEnCurso.await(5, TimeUnit.SECONDS));
            JavaFxTestSupport.runOnFxThreadAndWait(() -> assertTrue(triggerBtn.isDisabled()));
            assertEquals(1, llamadasRegistrar.get(), "Segundo clic concurrente debe ser ignorado");
            assertFalse(ejecutoEnFxat.get(), "registrarVenta debe ejecutarse fuera de FXAT");

            liberarPrimerEnvio.countDown();
            JavaFxTestSupport.awaitCondition(
                    () -> !triggerBtn.isDisabled(),
                    5L,
                    "Botón debe rehabilitarse tras error para permitir reintento");

            // Reintento tras fallo: debe conservar la misma idempotencyKeyModal
            JavaFxTestSupport.runOnFxThreadAndWait(() ->
                    ctrl.handleConfirmarCobro(new ActionEvent(triggerBtn, triggerBtn)));
            JavaFxTestSupport.awaitCondition(
                    () -> llamadasRegistrar.get() == 2 && !triggerBtn.isDisabled(),
                    5L,
                    "Reintento debe completar segundo envío fuera de FXAT");

            assertEquals(2, keysRecibidas.size());
            assertEquals(keyInicial, keysRecibidas.get(0));
            assertEquals(keyInicial, keysRecibidas.get(1),
                    "Reintento del mismo cobro modal debe reutilizar exactamente la misma idempotencyKey");

            // Nuevo initData debe rotar la clave de idempotencia
            JavaFxTestSupport.runOnFxThreadAndWait(() ->
                    ctrl.initData(new BigDecimal("10.00"), "EFECTIVO", List.of(), () -> { }));
            assertNotEquals(keyInicial, ctrl.getIdempotencyKeyModal());
        } finally {
            liberarPrimerEnvio.countDown();
        }
    }
}
