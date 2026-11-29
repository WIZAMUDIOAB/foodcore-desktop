package com.foodcore.controller;

import com.foodcore.controller.venta.DefaultVentaMesasCanalCoordinator;
import com.foodcore.controller.venta.VentaCatalogoPresenter;
import com.foodcore.controller.venta.VentaMesasCanalUiRenderer;
import com.foodcore.controller.venta.VentaPosMesasCatalogoHelper;
import com.foodcore.controller.venta.VentaPosTicketUiHelper;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.Producto;
import com.foodcore.model.Usuario;
import com.foodcore.service.VentaPosConsultaService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VentaPosMesasUnidasYLayoutUnitTest {

    @BeforeAll
    static void initToolkit() {
        JavaFxTestSupport.iniciarToolkit();
    }

    @Test
    @DisplayName("Mesa secundaria unida se muestra OCUPADA/UNIDA en POS y bloquea nueva venta independiente")
    void mesaSecundariaUnidaSeMuestraOcupadaYRedirigeAMesaPrincipal() throws Exception {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                TilePane tileMesas = new TilePane();
                Label lblResumen = new Label();
                Label lblHeader = new Label();
                Label lblBadge = new Label();
                Tab tabCatalogo = new Tab("Catálogo");
                Tab tabMesas = new Tab("Mesas");
                TabPane tabPane = new TabPane(tabCatalogo, tabMesas);

                AtomicBoolean aceptarRedireccion = new AtomicBoolean(false);
                AtomicInteger llamadasLimpiar = new AtomicInteger(0);
                AtomicReference<String> secConsultada = new AtomicReference<>();
                AtomicReference<String> princConsultada = new AtomicReference<>();

                DefaultVentaMesasCanalCoordinator coordinator = new DefaultVentaMesasCanalCoordinator(new VentaPosConsultaService()) {
                    @Override
                    public List<DetallePedido> listarDetallesPorPedido(int idPedido) {
                        return List.of();
                    }
                };
                VentaPosMesasCatalogoHelper helper = new VentaPosMesasCatalogoHelper(
                        coordinator,
                        new VentaMesasCanalUiRenderer(),
                        new VentaCatalogoPresenter(new VentaPosConsultaService()),
                        new VentaPosMesasCatalogoHelper.ControlesNavegacionPos(
                                tabPane, tabCatalogo, tabMesas, lblHeader, lblBadge, lblResumen),
                        new VentaPosMesasCatalogoHelper.ControlesMesasPos(
                                tileMesas, new FlowPane(), new HBox()),
                        new VentaPosMesasCatalogoHelper.ControlesCatalogoPos(
                                new TilePane(), new TextField(), new HBox()),
                        new VentaPosMesasCatalogoHelper.HostCallbacks() {
                            @Override
                            public void aplicarDetallesPedidoEnPOS(List<DetallePedido> detalles) {
                            }

                            @Override
                            public void limpiarCarritoLocalYDescuentos() {
                                llamadasLimpiar.incrementAndGet();
                            }

                            @Override
                            public void recalcularTotales() {
                            }

                            @Override
                            public void agregarProductoAVenta(Producto producto) {
                            }

                            @Override
                            public boolean confirmarAbrirMesaPrincipalDesdeSecundaria(String sec, String princ) {
                                secConsultada.set(sec);
                                princConsultada.set(princ);
                                return aceptarRedireccion.get();
                            }
                        }
                );

                Pedido pedidoPrincipal = new Pedido();
                pedidoPrincipal.setIdPedido(91);
                pedidoPrincipal.setNumeroMesa("01");
                pedidoPrincipal.setEstado("EN_PREPARACION");
                pedidoPrincipal.setTotal(new BigDecimal("84.00"));
                pedidoPrincipal.setFechaHora(LocalDateTime.of(2026, 11, 28, 12, 0));

                helper.aplicarEstadoMesasYCanalesEnUI(List.of(pedidoPrincipal), Map.of("02", "01"));

                VBox cardM02 = (VBox) tileMesas.getChildren().stream()
                        .filter(n -> "posMesaCard_02".equals(n.getId()))
                        .findFirst()
                        .orElseThrow();
                assertTrue(cardM02.getStyleClass().contains("pos-mesa-card-ocupada"));
                assertFalse(cardM02.getStyleClass().contains("pos-mesa-card-libre"));

                String textosM02 = cardM02.getChildren().stream()
                        .filter(Label.class::isInstance)
                        .map(n -> ((Label) n).getText())
                        .reduce("", (a, b) -> a + " | " + b);
                assertTrue(textosM02.contains("UNIDA → M01"));
                assertTrue(textosM02.contains("Mesa 02"));
                assertTrue(lblResumen.getText().startsWith("2 Ocupadas"));

                // Primer clic rechazado: bloquea creación de venta nueva independiente en mesa 02
                helper.seleccionarMesa("02");
                assertEquals("02", secConsultada.get());
                assertEquals("01", princConsultada.get());
                assertEquals("01", helper.getMesaSeleccionadaActual());
                assertEquals(0, llamadasLimpiar.get());

                // Segundo clic aceptado: abre directamente la cuenta de la mesa principal (01)
                aceptarRedireccion.set(true);
                helper.seleccionarMesa("02");
                assertEquals("01", helper.getMesaSeleccionadaActual());
                assertEquals(91, helper.getPedidoActivoId());

                result.complete(null);
            } catch (Throwable ex) {
                result.completeExceptionally(ex);
            }
        });
        result.get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("POS consolida acciones y aplica restricciones RBAC; Mermas y Sidebar evitan truncamientos")
    void validaConsolidacionPosRbacYMermasSidebarFxml() throws Exception {
        CompletableFuture<Void> fxCheck = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                MenuButton btnMasAcciones = new MenuButton("Más acciones");
                MenuItem miDividir = new MenuItem("Dividir Cuenta");
                MenuItem miAnular = new MenuItem("Anular Venta");

                Usuario mozo = new Usuario();
                mozo.setNombreRol("MOZO");
                VentaPosTicketUiHelper.aplicarRestriccionesMenuAccionesPos(
                        mozo, null, btnMasAcciones, miDividir, miAnular);
                assertFalse(btnMasAcciones.isVisible());
                assertFalse(btnMasAcciones.isManaged());
                assertTrue(miDividir.isDisable());
                assertTrue(miAnular.isDisable());

                Usuario admin = new Usuario();
                admin.setNombreRol("ADMIN");
                VentaPosTicketUiHelper.aplicarRestriccionesMenuAccionesPos(
                        admin, null, btnMasAcciones, miDividir, miAnular);
                assertTrue(btnMasAcciones.isVisible());
                assertFalse(miDividir.isDisable());
                assertFalse(miAnular.isDisable());
                fxCheck.complete(null);
            } catch (Throwable ex) {
                fxCheck.completeExceptionally(ex);
            }
        });
        fxCheck.get(5, TimeUnit.SECONDS);

        String posFxml = Files.readString(Path.of("src/main/resources/com/foodcore/view/VentaPOSView.fxml"));
        assertTrue(posFxml.contains("fx:id=\"btnMasAcciones\""));
        assertTrue(posFxml.contains("fx:id=\"miDividirCuenta\""));
        assertTrue(posFxml.contains("fx:id=\"miAnularVenta\""));
        assertTrue(posFxml.contains("fx:id=\"miArqueoCaja\""));
        assertFalse(posFxml.contains("fx:id=\"btnVerMesasPos\""));
        assertFalse(posFxml.contains("fx:id=\"btnTarjeta\""));
        assertFalse(posFxml.contains("fx:id=\"btnYape\""));

        String mermasFxml = Files.readString(Path.of("src/main/resources/com/foodcore/view/MermasView.fxml"));
        assertEquals(1, mermasFxml.split("fx:id=\"emptyState\"").length - 1);
        assertTrue(mermasFxml.contains("CONSTRAINED_RESIZE_POLICY"));
        assertTrue(mermasFxml.contains("Cantidad Descontada"));

        String mainLayoutFxml = Files.readString(Path.of("src/main/resources/com/foodcore/view/MainLayout.fxml"));
        assertTrue(mainLayoutFxml.contains("prefWidth=\"272.0\""));
    }
}
