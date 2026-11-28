package com.foodcore.controller;

import com.foodcore.config.AppContainer;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Pedido;
import com.foodcore.service.ImpresoraTermicaService;
import com.foodcore.service.PromocionService;
import com.foodcore.service.SalonService;
import com.foodcore.service.ReservasService;
import com.foodcore.model.ReservaMesa;
import com.foodcore.security.ActorContext;
import com.foodcore.util.AnimationUtils;
import com.foodcore.util.DialogService;
import com.foodcore.util.ToastService;
import com.foodcore.util.UiAsyncExecutor;
import com.foodcore.util.UiHostContext;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador de Salón y Comedores rediseñado según UI-REDESIGN-SPEC-FOODCORE-v1.1 (§8):
 * Tarjetas >= 120x120px, borde superior de 4px según estado (Libre/Ocupada/Por cobrar),
 * número de mesa en H1 centrado, tiempo de ocupación en caption y hover con traslación 150ms.
 */
public class SalonMesasController {

    private static final Logger LOGGER = Logger.getLogger(SalonMesasController.class.getName());
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");

    @FXML private FlowPane flowMesas;

    private final SalonService salonService;
    private final ReservasService reservasService;
    private final ImpresoraTermicaService impresoraService;
    private final PromocionService promocionService;
    private final Map<String, Pedido> pedidosActivosPorMesa = new HashMap<>();
    private final Map<String, ReservaMesa> reservasProximasPorMesa = new HashMap<>();

    public record LiquidacionMesa(
            List<DetalleVenta> itemsParaFacturar,
            BigDecimal subtotalBruto,
            BigDecimal descuentoPromociones,
            BigDecimal totalNeto,
            List<String> promocionesAplicadas) {
    }

    private record DatosSalon(Map<String, Pedido> pedidosActivos, Map<String, ReservaMesa> reservasProximas) {
    }

    private record PreCuentaMesa(
            Pedido pedidoActualizado,
            List<DetallePedido> detalles,
            LiquidacionMesa liquidacion) {
    }

    public SalonMesasController() {
        this(AppContainer.getDefault().resolve(SalonService.class),
                AppContainer.getDefault().resolve(ReservasService.class),
                AppContainer.getDefault().resolve(ImpresoraTermicaService.class),
                AppContainer.getDefault().resolve(PromocionService.class));
    }

    public SalonMesasController(SalonService salonService,
                                ReservasService reservasService,
                                ImpresoraTermicaService impresoraService) {
        this(salonService, reservasService, impresoraService,
                AppContainer.getDefault().resolve(PromocionService.class));
    }

    public SalonMesasController(SalonService salonService,
                                ReservasService reservasService,
                                ImpresoraTermicaService impresoraService,
                                PromocionService promocionService) {
        this.salonService = java.util.Objects.requireNonNull(salonService, "salonService");
        this.reservasService = java.util.Objects.requireNonNull(reservasService, "reservasService");
        this.impresoraService = java.util.Objects.requireNonNull(impresoraService, "impresoraService");
        this.promocionService = java.util.Objects.requireNonNull(promocionService, "promocionService");
    }

    @FXML
    public void initialize() {
        cargarMesas();
    }

    public void cargarMesasSincrono() {
        if (flowMesas == null) {
            return;
        }
        pedidosActivosPorMesa.clear();
        reservasProximasPorMesa.clear();
        try {
            List<Pedido> activos = salonService.listarPedidosActivosConConexion();
            for (Pedido p : activos) {
                if (p.getNumeroMesa() != null) {
                    pedidosActivosPorMesa.put(p.getNumeroMesa(), p);
                }
            }
            Map<String, ReservaMesa> proximas = reservasService.listarReservasProximasPorMesa(60);
            if (proximas != null) {
                reservasProximasPorMesa.putAll(proximas);
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "No se pudo consultar estado de mesas en BD (usando fallback offline): " + e.getMessage());
        }
        renderizarTarjetasMesas();
    }

    @FXML
    public void cargarMesas() {
        if (flowMesas == null) {
            return;
        }

        UiAsyncExecutor.ejecutarAsync(
            () -> {
                Map<String, Pedido> nuevosPedidos = new HashMap<>();
                List<Pedido> activos = salonService.listarPedidosActivosConConexion();
                for (Pedido p : activos) {
                    if (p.getNumeroMesa() != null) {
                        nuevosPedidos.put(p.getNumeroMesa(), p);
                    }
                }
                Map<String, ReservaMesa> nuevasReservas = new HashMap<>();
                try {
                    Map<String, ReservaMesa> proximas = reservasService.listarReservasProximasPorMesa(60);
                    if (proximas != null) {
                        nuevasReservas.putAll(proximas);
                    }
                } catch (Exception exRes) {
                    LOGGER.log(Level.WARNING, "No se pudieron consultar reservas próximas en lote", exRes);
                }
                return new DatosSalon(nuevosPedidos, nuevasReservas);
            },
            datos -> {
                pedidosActivosPorMesa.clear();
                pedidosActivosPorMesa.putAll(datos.pedidosActivos());
                reservasProximasPorMesa.clear();
                reservasProximasPorMesa.putAll(datos.reservasProximas());
                renderizarTarjetasMesas();
            },
            ex -> LOGGER.log(Level.WARNING, "Error al actualizar estado de mesas en BD", ex)
        );
    }

    public void renderizarTarjetasMesas() {
        if (flowMesas == null) {
            return;
        }
        flowMesas.getChildren().clear();
        LocalDateTime ahoraLima = LocalDateTime.now(ZONA_LIMA);

        for (int i = 1; i <= 12; i++) {
            final String numMesa = String.format("%02d", i);
            boolean tienePedido = pedidosActivosPorMesa.containsKey(numMesa);
            Pedido pedidoActivo = pedidosActivosPorMesa.get(numMesa);

            Button btnMesa = new Button();
            btnMesa.setPrefSize(195, 148);
            btnMesa.setMinSize(160, 140);
            btnMesa.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);

            VBox box = new VBox(8.0);
            box.setAlignment(Pos.CENTER);

            Label lblBadge = new Label();
            Label lblMesaNum = new Label("Mesa " + numMesa);
            lblMesaNum.getStyleClass().add("text-h1");
            lblMesaNum.setAlignment(Pos.CENTER);

            Label lblTiempoOcupacion = new Label();
            lblTiempoOcupacion.getStyleClass().add("text-caption");

            Label lblImporte = new Label();
            lblImporte.getStyleClass().add("text-mono");

            if (tienePedido && pedidoActivo != null) {
                String estado = pedidoActivo.getEstado() != null ? pedidoActivo.getEstado().toUpperCase() : "OCUPADA";
                boolean porCobrar = "LISTO".equals(estado) || "ENTREGADO".equals(estado) || "POR_COBRAR".equals(estado);

                if (porCobrar) {
                    btnMesa.getStyleClass().add("mesa-card-cobrar");
                    lblBadge.setText("POR COBRAR");
                    lblBadge.getStyleClass().add("badge-pill-warning");
                } else {
                    btnMesa.getStyleClass().add("mesa-card-ocupada");
                    lblBadge.setText("OCUPADA");
                    lblBadge.getStyleClass().add("badge-pill-accent");
                }

                long minOcupacion = calcularMinutosOcupacion(pedidoActivo, ahoraLima);
                lblTiempoOcupacion.setText("Ocupación: " + minOcupacion + " min");
                BigDecimal totalCard = pedidoActivo.getTotal() != null
                        ? pedidoActivo.getTotal().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                lblImporte.setText("S/ " + totalCard);

                box.getChildren().addAll(lblBadge, lblMesaNum, lblTiempoOcupacion, lblImporte);
                btnMesa.setOnAction(e -> gestionarMesaOcupada(numMesa, pedidoActivo));
            } else {
                ReservaMesa resProx = reservasProximasPorMesa.get(numMesa);
                boolean tieneReserva = resProx != null;
                String horaRes = tieneReserva && resProx.getHoraTexto() != null ? resProx.getHoraTexto() : "";

                if (tieneReserva) {
                    btnMesa.getStyleClass().add("mesa-card-reservada");
                    lblBadge.setText("RESERVADA " + horaRes);
                    lblBadge.getStyleClass().add("fc-mesa-badge-warning");
                } else {
                    btnMesa.getStyleClass().add("mesa-card-libre");
                    lblBadge.setText("LIBRE");
                    lblBadge.getStyleClass().add("badge-pill-neutral");
                }
                lblTiempoOcupacion.setText("Disponible · 4 pax");
                lblImporte.setText("S/ 0.00");
                lblImporte.getStyleClass().setAll("text-mono-sm");

                box.getChildren().addAll(lblBadge, lblMesaNum, lblTiempoOcupacion, lblImporte);
                btnMesa.setOnAction(e -> abrirTomaPedido(numMesa));
            }

            btnMesa.setGraphic(box);
            AnimationUtils.attachHoverLift(btnMesa);
            AnimationUtils.attachTactileFeedback(btnMesa);
            flowMesas.getChildren().add(btnMesa);
        }
    }

    private long calcularMinutosOcupacion(Pedido pedido, LocalDateTime ahoraLima) {
        if (pedido.getFechaHora() == null) {
            return 14L;
        }
        long min = Duration.between(pedido.getFechaHora(), ahoraLima).toMinutes();
        return Math.max(1L, min);
    }

    public Map<String, Pedido> getPedidosActivosPorMesa() {
        return pedidosActivosPorMesa;
    }

    FlowPane getFlowMesas() {
        return flowMesas;
    }

    private void abrirTomaPedido(String mesa) {
        abrirTomaPedido(mesa, null);
    }

    private void abrirTomaPedido(String mesa, Pedido pedidoExistente) {
        try {
            FXMLLoader loader = AppContainer.getDefault().createLoader(
                    getClass().getResource("/com/foodcore/view/MozoOrderView.fxml"));
            Parent root = loader.load();

            MozoOrderController controller = loader.getController();
            controller.setNumeroMesa(mesa);
            if (pedidoExistente != null && pedidoExistente.getIdPedido() > 0) {
                controller.cargarPedidoExistenteAsync(pedidoExistente);
            }

            Stage stage = new Stage();
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setTitle("Comanda de Salón - Mesa " + mesa);

            Scene scene = new Scene(root, 1060, 720);
            stage.setMinWidth(960);
            stage.setMinHeight(680);
            UiHostContext.applyStylesheets(scene);

            AnimationUtils.animateModalEnter(root);

            stage.setScene(scene);
            stage.setOnCloseRequest(ev -> {
                stage.close();
                stage.setScene(null);
            });
            stage.showAndWait();

            cargarMesas();
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Error al abrir toma de pedido", e);
        }
    }

    private void gestionarMesaOcupada(String mesa, Pedido pedido) {
        Alert alert = DialogService.crearAlerta(
                Alert.AlertType.CONFIRMATION,
                "Gestión Operativa · Mesa " + mesa,
                "Mesa " + mesa + " · Comanda Activa #" + pedido.getIdPedido() + " (Total: S/ " + pedido.getTotal() + ")",
                "Estado: " + pedido.getEstado() + "\nSeleccione la operación a ejecutar:");

        ButtonType btnAgregarMas = new ButtonType("Agregar Platos");
        ButtonType btnTransferir = new ButtonType("Transferir Mesa");
        ButtonType btnUnir = new ButtonType("Unir Mesas");
        ButtonType btnPreCuenta = new ButtonType("Pre-Cuenta");
        ButtonType btnCobrarMesa = new ButtonType("Cobrar Mesa");
        ButtonType btnCancelar = new ButtonType("Cerrar", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(btnAgregarMas, btnTransferir, btnUnir, btnPreCuenta, btnCobrarMesa, btnCancelar);

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent()) {
            ButtonType sel = result.get();
            if (sel == btnAgregarMas) {
                abrirTomaPedido(mesa, pedido);
            } else if (sel == btnTransferir) {
                ejecutarTransferenciaDesde(mesa);
            } else if (sel == btnUnir) {
                ejecutarUnionDesde(mesa);
            } else if (sel == btnPreCuenta) {
                emitirPreCuentaMesa(mesa, pedido);
            } else if (sel == btnCobrarMesa) {
                abrirLiquidacionFiscalMesa(mesa, pedido);
            }
        }
    }

    public void ejecutarTransferenciaDesde(String mesaOrigen) {
        List<String> destinos = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            String m = String.format("%02d", i);
            if (!m.equals(mesaOrigen) && !pedidosActivosPorMesa.containsKey(m)) {
                destinos.add(m);
            }
        }
        if (destinos.isEmpty()) {
            ToastService.mostrarAdvertencia("No hay mesas libres disponibles para transferir el pedido.");
            return;
        }

        DialogService.crearChoiceDialog(
                destinos.get(0),
                destinos,
                "Transferir Mesa",
                "Mover comanda activa de Mesa " + mesaOrigen + " a otra mesa",
                "Seleccione Mesa Destino:").showAndWait().ifPresent(dest -> {
            int idActor = ActorContext.requireSessionUserId("transferirMesa");
            UiAsyncExecutor.ejecutarVoidAsync(
                () -> salonService.transferirMesa(mesaOrigen, dest, idActor),
                () -> {
                    ToastService.mostrarExito(
                            "Comanda transferida exitosamente de Mesa " + mesaOrigen + " a Mesa " + dest);
                    cargarMesas();
                },
                ex -> {
                    LOGGER.log(Level.WARNING, "Error al transferir mesa", ex);
                    ToastService.mostrarError(
                            "Error al transferir: " + (ex != null ? ex.getMessage() : "desconocido"));
                }
            );
        });
    }

    public void ejecutarUnionDesde(String mesaPrincipal) {
        List<String> disponibles = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            String m = String.format("%02d", i);
            if (!m.equals(mesaPrincipal) && !pedidosActivosPorMesa.containsKey(m)) {
                disponibles.add(m);
            }
        }
        if (disponibles.isEmpty()) {
            ToastService.mostrarAdvertencia("No hay mesas libres para unir a la Mesa " + mesaPrincipal);
            return;
        }

        DialogService.crearChoiceDialog(
                disponibles.get(0),
                disponibles,
                "Unir Mesas",
                "Unir Mesa Secundaria con Mesa Principal " + mesaPrincipal,
                "Seleccione mesa adicional a unificar:").showAndWait().ifPresent(sec -> {
            int idActor = ActorContext.requireSessionUserId("unirMesas");
            UiAsyncExecutor.ejecutarVoidAsync(
                () -> salonService.unirMesas(mesaPrincipal, List.of(sec), idActor),
                () -> {
                    ToastService.mostrarExito(
                            "Mesas unidas exitosamente: Mesa " + mesaPrincipal + " + Mesa " + sec);
                    cargarMesas();
                },
                ex -> {
                    LOGGER.log(Level.WARNING, "Error al unir mesas", ex);
                    ToastService.mostrarError(
                            "Error al unir mesas: " + (ex != null ? ex.getMessage() : "desconocido"));
                }
            );
        });
    }

    public void emitirPreCuentaMesa(String mesa, Pedido pedido) {
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                List<DetallePedido> detalles = salonService.listarDetallesPedido(pedido.getIdPedido());
                if (detalles.isEmpty()) {
                    return new PreCuentaMesa(pedido, List.of(), null);
                }
                LiquidacionMesa liq = calcularLiquidacionMesaConPromociones(pedido, detalles);
                Pedido pedidoPreCuenta = new Pedido();
                pedidoPreCuenta.setIdPedido(pedido.getIdPedido());
                pedidoPreCuenta.setNumeroMesa(pedido.getNumeroMesa());
                pedidoPreCuenta.setFechaHora(pedido.getFechaHora());
                pedidoPreCuenta.setClienteNombre(pedido.getClienteNombre());
                pedidoPreCuenta.setTotal(liq.totalNeto());
                return new PreCuentaMesa(pedidoPreCuenta, detalles, liq);
            },
            res -> {
                if (res.detalles().isEmpty()) {
                    ToastService.mostrarAdvertencia("La comanda no tiene platos registrados.");
                    return;
                }
                impresoraService.imprimirPreCuenta(
                        res.pedidoActualizado(),
                        res.detalles(),
                        null,
                        res.liquidacion().descuentoPromociones(),
                        res.liquidacion().promocionesAplicadas());
                ToastService.mostrarExito(
                        "Pre-cuenta emitida para Mesa " + mesa + " (Comanda #" + pedido.getIdPedido() + ").");
            },
            ex -> {
                LOGGER.log(Level.WARNING, "Error emitiendo pre-cuenta", ex);
                ToastService.mostrarError(
                        "Error al emitir pre-cuenta: " + (ex != null ? ex.getMessage() : "desconocido"));
            }
        );
    }

    @FXML
    public void handleTransferirMesaDialog() {
        if (pedidosActivosPorMesa.isEmpty()) {
            ToastService.mostrarAdvertencia("No hay mesas ocupadas actualmente para transferir.");
            return;
        }
        List<String> ocupadas = new ArrayList<>(pedidosActivosPorMesa.keySet());
        DialogService.crearChoiceDialog(
                ocupadas.get(0),
                ocupadas,
                "Transferir Mesa",
                "Seleccionar mesa con comanda activa a transferir",
                "Mesa Origen:").showAndWait().ifPresent(this::ejecutarTransferenciaDesde);
    }

    @FXML
    public void handleUnirMesasDialog() {
        if (pedidosActivosPorMesa.isEmpty()) {
            ToastService.mostrarAdvertencia("No hay mesas ocupadas actualmente para unir.");
            return;
        }
        List<String> ocupadas = new ArrayList<>(pedidosActivosPorMesa.keySet());
        DialogService.crearChoiceDialog(
                ocupadas.get(0),
                ocupadas,
                "Unir Mesas",
                "Seleccionar mesa principal con comanda activa",
                "Mesa Principal:").showAndWait().ifPresent(this::ejecutarUnionDesde);
    }

    @FXML
    public void handleAbrirReservas() {
        try {
            FXMLLoader loader = AppContainer.getDefault().createLoader(
                    getClass().getResource("/com/foodcore/view/ReservasView.fxml"));
            Parent root = loader.load();
            Stage stage = new Stage();
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setTitle("Libro de Reservas y Bloqueo Preventivo de Salón");
            Scene scene = new Scene(root, 1140, 720);
            UiHostContext.applyStylesheets(scene);
            stage.setScene(scene);
            stage.showAndWait();
            cargarMesas();
        } catch (Exception ex) {
            LOGGER.log(Level.WARNING, "Error abriendo libro de reservas", ex);
        }
    }

    LiquidacionMesa calcularLiquidacionMesaConPromociones(Pedido pedido, List<DetallePedido> detallesPed) {
        List<DetalleVenta> itemsParaFacturar = new ArrayList<>();
        BigDecimal bruto = BigDecimal.ZERO;
        if (detallesPed != null) {
            for (DetallePedido dp : detallesPed) {
                BigDecimal sub = dp.getSubtotal() != null
                        ? dp.getSubtotal().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                DetalleVenta dv = new DetalleVenta(
                    0,
                    0,
                    dp.getIdProducto(),
                    dp.getCantidad(),
                    dp.getPrecioUnitario(),
                    sub
                );
                dv.setNombreProducto(dp.getNombreProducto());
                dv.setNotasPreparacion(dp.getNotasPreparacion());
                itemsParaFacturar.add(dv);
                bruto = bruto.add(sub);
            }
        }
        if (bruto.compareTo(BigDecimal.ZERO) <= 0 && pedido != null && pedido.getTotal() != null) {
            bruto = pedido.getTotal().setScale(2, RoundingMode.HALF_UP);
        }
        PromocionService.ResultadoEvaluacion eval = promocionService.evaluarPromociones(itemsParaFacturar, bruto);
        BigDecimal descuento = eval.tieneDescuento()
                ? eval.getDescuentoTotal().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalNeto = eval.getTotalFinal() != null
                ? eval.getTotalFinal().setScale(2, RoundingMode.HALF_UP)
                : bruto.subtract(descuento).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return new LiquidacionMesa(
                List.copyOf(itemsParaFacturar),
                bruto.setScale(2, RoundingMode.HALF_UP),
                descuento,
                totalNeto,
                eval.getPromocionesAplicadas());
    }

    private void abrirLiquidacionFiscalMesa(String mesa, Pedido pedido) {
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                List<DetallePedido> detallesPed = salonService.listarDetallesPedido(pedido.getIdPedido());
                if (detallesPed.isEmpty()) {
                    return null;
                }
                return calcularLiquidacionMesaConPromociones(pedido, detallesPed);
            },
            liq -> {
                if (liq == null || liq.itemsParaFacturar().isEmpty()) {
                    ToastService.mostrarAdvertencia("El pedido no contiene ítems para facturar.");
                    return;
                }

                try {
                    FXMLLoader loader = AppContainer.getDefault().createLoader(
                            getClass().getResource("/com/foodcore/view/CobroModalView.fxml"));
                    Parent root = loader.load();

                    CobroModalController ctrl = loader.getController();
                    ctrl.setIdPedidoAsociado(pedido.getIdPedido());
                    ctrl.initData(
                        liq.totalNeto(),
                        liq.descuentoPromociones(),
                        BigDecimal.ZERO,
                        0,
                        null,
                        "EFECTIVO",
                        new ArrayList<>(liq.itemsParaFacturar()),
                        () -> UiAsyncExecutor.ejecutarVoidAsync(
                            () -> salonService.liberarMesas(pedido.getIdPedido()),
                            this::cargarMesas,
                            ex -> {
                                LOGGER.log(Level.WARNING, "Error al liberar mesas unidas tras cobro", ex);
                                cargarMesas();
                            }
                        )
                    );

                    Stage stage = new Stage();
                    stage.initModality(Modality.APPLICATION_MODAL);
                    stage.setTitle("Liquidación y Facturación · Mesa " + mesa + " (Comanda #" + pedido.getIdPedido() + ")");

                    Scene scene = new Scene(root);
                    UiHostContext.applyStylesheets(scene);

                    AnimationUtils.animateModalEnter(root);

                    stage.setScene(scene);
                    stage.sizeToScene();
                    stage.setResizable(false);
                    stage.showAndWait();
                } catch (IOException ex) {
                    LOGGER.log(Level.SEVERE, "Error al iniciar liquidación de mesa " + mesa, ex);
                    ToastService.mostrarError("No se pudo abrir la pasarela de cobro: " + ex.getMessage());
                }
            },
            ex -> {
                LOGGER.log(Level.SEVERE, "Error al iniciar liquidación de mesa " + mesa, ex);
                ToastService.mostrarError(
                        "No se pudo abrir la pasarela de cobro: " + (ex != null ? ex.getMessage() : "desconocido"));
            }
        );
    }

    @FXML
    public void handleNuevoTakeaway() {
        abrirTomaPedido("LLEVAR");
    }

    @FXML
    public void handleNuevoDelivery() {
        abrirTomaPedido("DELIVERY");
    }
}
