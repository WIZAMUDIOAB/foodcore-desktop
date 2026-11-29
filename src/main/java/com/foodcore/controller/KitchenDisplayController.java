package com.foodcore.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.foodcore.config.AppContainer;
import com.foodcore.controller.dashboard.LifecycleAwareController;
import com.foodcore.model.DetallePedido;
import com.foodcore.service.PedidoService;
import com.foodcore.util.AnimationUtils;
import com.foodcore.net.ServidorSockets;
import com.foodcore.util.UiAsyncExecutor;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.awt.Toolkit;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador KDS con tablero Kanban de 4 columnas (Pendiente -> En preparación -> Listo -> Historial),
 * 1 tarjeta por ítem con cronómetro y color SLA independiente (detalle_pedido.enviado_en)
 * en zona horaria America/Lima según UI-REDESIGN-SPEC-FOODCORE-v1.1 (§7), SPEC-FOODCORE-v1.0 (§8.5) y v4.4.0.
 */
public class KitchenDisplayController implements LifecycleAwareController {

    private static final Logger LOGGER = Logger.getLogger(KitchenDisplayController.class.getName());
    public static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    public static final String TIMER_FONT_FAMILY = KdsUiConstants.TIMER_FONT_FAMILY;
    public static final double TIMER_FONT_SIZE = KdsUiConstants.TIMER_FONT_SIZE;

    @FXML private VBox vboxColPendiente;
    @FXML private VBox vboxColEnPreparacion;
    @FXML private VBox vboxColListo;
    @FXML private VBox vboxColHistorial;
    @FXML private Label lblCountPendiente;
    @FXML private Label lblCountEnPreparacion;
    @FXML private Label lblCountListo;
    @FXML private Label lblCountHistorial;
    @FXML private FlowPane flowComandas;
    @FXML private Label lblSocketStatus;
    @FXML private Label lblContadorActivas;

    private final PedidoService pedidoService;
    private final Map<Integer, ComandaCardController> tarjetasActivas = new ConcurrentHashMap<>();
    private final List<ComandaCardController> tarjetasRenderizadas = new CopyOnWriteArrayList<>();
    private final Set<Integer> itemsDespachadosLocal = Collections.synchronizedSet(new HashSet<>());
    private final Set<Integer> itemsSimuladosLocal = Collections.synchronizedSet(new HashSet<>());
    private Timeline autoSyncTimer;
    private volatile boolean detenido = false;

    public KitchenDisplayController() {
        this(AppContainer.getDefault().pedidoService());
    }

    public KitchenDisplayController(PedidoService pedidoService) {
        this.pedidoService = java.util.Objects.requireNonNull(pedidoService, "pedidoService no puede ser nulo");
    }

    @FXML
    public void initialize() {
        detenido = false;
        iniciarServidorSockets();
        cargarComandasDesdeBD();
        iniciarAutoSincronizacion();
    }

    private void iniciarServidorSockets() {
        ServidorSockets server = ServidorSockets.getInstance();
        server.setMensajeListener(
                json -> UiAsyncExecutor.runOnFxIfActive(() -> !detenido, () -> procesarMensajeSocket(json)));
        server.iniciar();
    }

    private void iniciarAutoSincronizacion() {
        if (autoSyncTimer != null) {
            autoSyncTimer.stop();
        }
        autoSyncTimer = new Timeline(new KeyFrame(Duration.seconds(4), event -> sincronizarNuevasComandas()));
        autoSyncTimer.setCycleCount(Timeline.INDEFINITE);
        autoSyncTimer.play();
    }

    @FXML
    public void handleRefrescar(ActionEvent event) {
        itemsDespachadosLocal.clear();
        itemsSimuladosLocal.clear();
        cargarComandasDesdeBD();
    }

    private void cargarComandasDesdeBD() {
        if (detenido) {
            return;
        }
        UiAsyncExecutor.ejecutarAsync(
            () -> pedidoService.listarItemsPendientesCocina(),
            itemsPendientes -> {
                if (detenido) {
                    return;
                }
                renderizarItemsKds(itemsPendientes, LocalDateTime.now(ZONA_LIMA));
            },
            e -> {
                LOGGER.log(Level.SEVERE, "Error al cargar ítems de cocina desde BD", e);
                recalcularContadoresKanban();
            }
        );
    }

    /**
     * Renderiza las tarjetas individuales por cada {@link DetallePedido} en la columna Kanban correspondiente
     * calculando su tiempo desde {@code enviado_en} sin reiniciar cronómetros de otros ítems (§7).
     */
    public void renderizarItemsKds(List<DetallePedido> items, LocalDateTime referenciaLima) {
        renderizarItemsKds(items, referenciaLima, false);
    }

    private void renderizarItemsKds(List<DetallePedido> items, LocalDateTime referenciaLima, boolean sonSimulados) {
        detenerYLimpiarTarjetasActivas();
        if (!sonSimulados) {
            itemsSimuladosLocal.clear();
        }
        limpiarContenedores();

        LocalDateTime ref = referenciaLima != null ? referenciaLima : LocalDateTime.now(ZONA_LIMA);
        for (DetallePedido item : items) {
            int key = obtenerClaveItem(item);
            if (key > 0 && itemsDespachadosLocal.contains(key)) {
                continue;
            }
            if (sonSimulados && key != 0) {
                itemsSimuladosLocal.add(key);
            }
            int segundos = item.calcularSegundosDesdeEnvio(ref);
            String comandaCode = String.format("COM-%04d-IT%02d", item.getIdPedido(), item.getIdDetallePedido());
            String mesa = item.getNumeroMesa() != null ? item.getNumeroMesa() : "01";
            String estado = item.getEstadoCocina() != null ? item.getEstadoCocina() : "PENDIENTE";
            crearTarjetaPorItem(key, item.getIdPedido(), item.getIdDetallePedido(), mesa, comandaCode, estado, segundos, item);
        }
        recalcularContadoresKanban();
    }

    private void detenerYLimpiarTarjetasActivas() {
        Set<ComandaCardController> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        snapshot.addAll(tarjetasRenderizadas);
        snapshot.addAll(tarjetasActivas.values());
        for (ComandaCardController card : snapshot) {
            if (card != null) {
                card.detenerRecursos();
            }
        }
        tarjetasRenderizadas.clear();
        tarjetasActivas.clear();
    }

    private void limpiarContenedores() {
        if (vboxColPendiente != null) {
            vboxColPendiente.getChildren().clear();
        }
        if (vboxColEnPreparacion != null) {
            vboxColEnPreparacion.getChildren().clear();
        }
        if (vboxColListo != null) {
            vboxColListo.getChildren().clear();
        }
        if (vboxColHistorial != null) {
            vboxColHistorial.getChildren().clear();
        }
        if (flowComandas != null) {
            flowComandas.getChildren().clear();
        }
    }

    private int obtenerClaveItem(DetallePedido item) {
        if (item.getIdDetallePedido() > 0) {
            return item.getIdDetallePedido();
        }
        return item.getIdPedido();
    }

    private void sincronizarNuevasComandas() {
        if (detenido) {
            return;
        }
        UiAsyncExecutor.ejecutarAsync(
            () -> pedidoService.listarItemsPendientesCocina(),
            itemsBD -> {
                if (detenido) {
                    return;
                }
                LocalDateTime ahoraLima = LocalDateTime.now(ZONA_LIMA);
                Set<Integer> idsPendientesEnBD = new HashSet<>();
                List<DetallePedido> nuevosItems = new ArrayList<>();

                for (DetallePedido item : itemsBD) {
                    int key = obtenerClaveItem(item);
                    if (itemsDespachadosLocal.contains(key)) {
                        continue;
                    }
                    idsPendientesEnBD.add(key);
                    if (!tarjetasActivas.containsKey(key)) {
                        nuevosItems.add(item);
                    }
                }

                List<Integer> idsAEliminar = new ArrayList<>();
                for (Map.Entry<Integer, ComandaCardController> entry : tarjetasActivas.entrySet()) {
                    Integer id = entry.getKey();
                    ComandaCardController ctrl = entry.getValue();
                    if (id > 0
                            && !idsPendientesEnBD.contains(id)
                            && !itemsSimuladosLocal.contains(id)
                            && !"ENTREGADO".equalsIgnoreCase(ctrl.getEstadoActual())) {
                        idsAEliminar.add(id);
                    }
                }

                if (!nuevosItems.isEmpty() || !idsAEliminar.isEmpty()) {
                    for (Integer id : idsAEliminar) {
                        ComandaCardController card = tarjetasActivas.remove(id);
                        if (card != null) {
                            card.detenerRecursos();
                            tarjetasRenderizadas.remove(card);
                            removerDeColumnas(card.getCardContainer());
                        }
                    }

                    for (DetallePedido item : nuevosItems) {
                        int key = obtenerClaveItem(item);
                        if (!tarjetasActivas.containsKey(key) && !itemsDespachadosLocal.contains(key)) {
                            int seg = item.calcularSegundosDesdeEnvio(ahoraLima);
                            String comandaCode = String.format("COM-%04d-IT%02d", item.getIdPedido(), item.getIdDetallePedido());
                            String mesa = item.getNumeroMesa() != null ? item.getNumeroMesa() : "01";
                            String estado = item.getEstadoCocina() != null ? item.getEstadoCocina() : "PENDIENTE";
                            crearTarjetaPorItem(key, item.getIdPedido(), item.getIdDetallePedido(), mesa, comandaCode, estado, seg, item);
                            emitirBeepSonoro();
                        }
                    }
                    recalcularContadoresKanban();
                }
            },
            e -> LOGGER.log(Level.FINE, "Sincronización periódica KDS omitida temporalmente", e)
        );
    }

    private void procesarMensajeSocket(ObjectNode json) {
        if (detenido) {
            return;
        }
        String accion = json.hasNonNull("accion") ? json.get("accion").asText("") : json.path("type").asText("");
        if ("NUEVA_COMANDA".equals(accion) || "COMANDA_NUEVA".equals(accion) || "ITEMS_ADICIONALES".equals(accion)) {
            int idPed = json.path("idPedido").asInt(0);
            String mesa = json.hasNonNull("mesa") ? json.get("mesa").asText("01") : "01";
            String tipoPedido = json.hasNonNull("tipoPedido") ? json.get("tipoPedido").asText(null) : null;
            String clienteNombre = json.hasNonNull("clienteNombre") ? json.get("clienteNombre").asText(null) : null;
            String comandaBase = json.hasNonNull("numeroComanda") ? json.get("numeroComanda").asText("COM-AUTO") : "COM-AUTO";

            emitirBeepSonoro();

            JsonNode itemsNode = json.get("items");
            if (itemsNode != null && itemsNode.isArray()) {
                int idx = 1;
                for (JsonNode obj : itemsNode) {
                    int idDet = obj.hasNonNull("idDetallePedido") ? obj.get("idDetallePedido").asInt(0) : -(idPed * 100 + idx);
                    if (idDet > 0 && (tarjetasActivas.containsKey(idDet) || itemsDespachadosLocal.contains(idDet))) {
                        idx++;
                        continue;
                    }
                    DetallePedido dp = new DetallePedido();
                    dp.setIdPedido(idPed);
                    dp.setIdDetallePedido(Math.max(0, idDet));
                    dp.setNumeroMesa(mesa);
                    dp.setTipoPedido(tipoPedido);
                    dp.setClienteNombre(clienteNombre);
                    dp.setNombreProducto(obj.path("producto").asText(""));
                    if (obj.hasNonNull("variante")) {
                        dp.setNombreVariante(obj.get("variante").asText(""));
                    }
                    if (obj.hasNonNull("modificadores")) {
                        dp.setModificadoresTexto(obj.get("modificadores").asText(""));
                    }
                    if (obj.hasNonNull("idCombo")) {
                        dp.setIdCombo(obj.get("idCombo").asInt(0));
                    }
                    if (obj.hasNonNull("componentes")) {
                        dp.setComboComponentesTexto(obj.get("componentes").asText(""));
                    }
                    dp.setCantidad(obj.path("cantidad").asInt(1));
                    dp.setNotasPreparacion(obj.path("notas").asText(""));
                    dp.setEnviadoEn(LocalDateTime.now(ZONA_LIMA));

                    int segundos = dp.calcularSegundosDesdeEnvio(LocalDateTime.now(ZONA_LIMA));
                    crearTarjetaPorItem(idDet, idPed, dp.getIdDetallePedido(), mesa, comandaBase + "-IT" + idx, "PENDIENTE", segundos, dp);
                    idx++;
                }
            }
        }
    }

    private void crearTarjetaPorItem(int keyMapa,
                                     int idPedido,
                                     int idDetallePedido,
                                     String mesa,
                                     String comanda,
                                     String estado,
                                     int segundos,
                                     DetallePedido item) {
        try {
            FXMLLoader loader = AppContainer.getDefault().createLoader(
                    getClass().getResource("/com/foodcore/view/ComandaCard.fxml"));
            Parent cardNode = loader.load();
            ComandaCardController cardCtrl = loader.getController();
            cardCtrl.initData(mesa, comanda, estado, item.getTipoPedido(), item.getClienteNombre());
            cardCtrl.aplicarEstiloCronometro(TIMER_FONT_FAMILY, TIMER_FONT_SIZE);
            cardCtrl.setIdPedido(idPedido);
            cardCtrl.setIdDetallePedido(idDetallePedido);
            cardCtrl.setPrioridad(item.getPrioridad());
            cardCtrl.setSegundosTranscurridos(segundos);
            cardCtrl.agregarPlatoDetalle(item);
            cardCtrl.setOnDragReordenarListener(this::reordenarTarjetaSobreDestino);

            cardCtrl.setOnEstadoCambiadoListener((ctrl, nuevoEstado) -> {
                ubicarEnColumnaKanban(ctrl.getCardContainer(), nuevoEstado);
                recalcularContadoresKanban();
            });

            cardCtrl.setOnDespachadoListener(c -> {
                moverTarjetaAHistorialSinRecargar(keyMapa, c);
            });

            tarjetasRenderizadas.add(cardCtrl);
            if (keyMapa != 0) {
                ComandaCardController anterior = tarjetasActivas.put(keyMapa, cardCtrl);
                if (anterior != null && anterior != cardCtrl) {
                    anterior.detenerRecursos();
                    tarjetasRenderizadas.remove(anterior);
                }
            }

            AnimationUtils.animateModalEnter(cardNode);
            ubicarEnColumnaKanban(cardNode, estado);
            recalcularContadoresKanban();
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Error al instanciar tarjeta KDS por ítem", e);
        }
    }

    /**
     * Marca un pedido completo como ENTREGADO de forma NO destructiva (v4.4.0 §1):
     * NO llama a {@link #cargarComandasDesdeBD()}, sino que busca la(s) tarjeta(s) del pedido,
     * las elimina únicamente de la columna LISTO, las mueve a la 4ta columna HISTORIAL
     * y actualiza los contadores numéricos de todas las columnas.
     */
    public void marcarEntregado(int idPedido) {
        List<Map.Entry<Integer, ComandaCardController>> coincidentes = new ArrayList<>();
        for (Map.Entry<Integer, ComandaCardController> entry : tarjetasActivas.entrySet()) {
            if (entry.getValue().getIdPedido() == idPedido) {
                coincidentes.add(entry);
            }
        }

        if (idPedido > 0) {
            final List<Integer> idsDetalle = coincidentes.stream()
                    .map(e -> e.getValue().getIdDetallePedido())
                    .filter(id -> id > 0)
                    .toList();
            UiAsyncExecutor.ejecutarVoidAsync(
                () -> pedidoService.marcarPedidoEntregadoKds(idsDetalle, idPedido),
                null,
                ex -> LOGGER.log(Level.FINE, "Aviso marcando pedido entregado en BD", ex)
            );
        }

        Runnable uiTask = () -> {
            for (Map.Entry<Integer, ComandaCardController> entry : coincidentes) {
                ComandaCardController ctrl = entry.getValue();
                ctrl.detenerRecursos();
                ctrl.aplicarEstadoVisual("ENTREGADO");
                moverTarjetaAHistorialSinRecargar(entry.getKey(), ctrl);
            }
            recalcularContadoresKanban();
        };

        UiAsyncExecutor.runOnFxIfActive(() -> !detenido, uiTask);
    }

    /**
     * Marca un ítem individual como ENTREGADO moviéndolo únicamente de LISTO a HISTORIAL sin recargar el tablero.
     */
    public void marcarEntregadoItem(int idDetallePedido) {
        ComandaCardController ctrl = tarjetasActivas.get(idDetallePedido);
        if (ctrl == null) {
            for (ComandaCardController c : tarjetasActivas.values()) {
                if (c.getIdDetallePedido() == idDetallePedido) {
                    ctrl = c;
                    break;
                }
            }
        }
        if (ctrl != null) {
            ctrl.handleEntregado(null);
        }
    }

    private void moverTarjetaAHistorialSinRecargar(int keyMapa, ComandaCardController c) {
        if (keyMapa > 0) {
            itemsDespachadosLocal.add(keyMapa);
        }
        if (c == null || c.getCardContainer() == null) {
            return;
        }
        removerDeColumnas(c.getCardContainer());
        if (vboxColHistorial != null) {
            if (!vboxColHistorial.getChildren().contains(c.getCardContainer())) {
                vboxColHistorial.getChildren().add(c.getCardContainer());
            }
        } else if (keyMapa != 0) {
            tarjetasActivas.remove(keyMapa);
            c.detenerRecursos();
            tarjetasRenderizadas.remove(c);
        }
        recalcularContadoresKanban();
    }

    private void ubicarEnColumnaKanban(Parent cardNode, String estado) {
        removerDeColumnas(cardNode);
        String est = estado != null ? estado.toUpperCase() : "PENDIENTE";
        if ("ENTREGADO".equals(est) && vboxColHistorial != null) {
            vboxColHistorial.getChildren().add(cardNode);
        } else if ("EN_PREPARACION".equals(est) && vboxColEnPreparacion != null) {
            vboxColEnPreparacion.getChildren().add(cardNode);
        } else if ("LISTO".equals(est) && vboxColListo != null) {
            vboxColListo.getChildren().add(cardNode);
        } else if (vboxColPendiente != null) {
            vboxColPendiente.getChildren().add(cardNode);
        } else if (flowComandas != null) {
            flowComandas.getChildren().add(cardNode);
        }
    }

    private void removerDeColumnas(Parent cardNode) {
        if (vboxColPendiente != null) {
            vboxColPendiente.getChildren().remove(cardNode);
        }
        if (vboxColEnPreparacion != null) {
            vboxColEnPreparacion.getChildren().remove(cardNode);
        }
        if (vboxColListo != null) {
            vboxColListo.getChildren().remove(cardNode);
        }
        if (vboxColHistorial != null) {
            vboxColHistorial.getChildren().remove(cardNode);
        }
        if (flowComandas != null) {
            flowComandas.getChildren().remove(cardNode);
        }
    }

    /** Mueve la tarjeta origen a la posición de destino en el Kanban KDS y persiste prioridades (v5.2.0). */
    public void reordenarTarjetaSobreDestino(int idDetalleOrigen, int idDetalleDestino) {
        ComandaCardController destino = tarjetasActivas.get(idDetalleDestino);
        if (destino == null || destino.getCardContainer() == null) {
            return;
        }
        VBox col = resolverColumnaPadre(destino.getCardContainer());
        if (col == null) {
            return;
        }
        int idxDestino = col.getChildren().indexOf(destino.getCardContainer());
        if (idxDestino >= 0) {
            reordenarTarjetaManual(idDetalleOrigen, idxDestino, col);
        }
    }

    /** Reubica una tarjeta KDS al índice indicado dentro de su columna y persiste el orden en BD. */
    public void reordenarTarjetaManual(int idDetalleOrigen, int nuevaPosicion) {
        ComandaCardController origen = tarjetasActivas.get(idDetalleOrigen);
        if (origen == null || origen.getCardContainer() == null) {
            return;
        }
        VBox col = resolverColumnaPadre(origen.getCardContainer());
        if (col != null) {
            reordenarTarjetaManual(idDetalleOrigen, nuevaPosicion, col);
        }
    }

    private void reordenarTarjetaManual(int idDetalleOrigen, int nuevaPosicion, VBox columna) {
        ComandaCardController origen = tarjetasActivas.get(idDetalleOrigen);
        if (origen == null || origen.getCardContainer() == null || columna == null) {
            return;
        }
        Parent nodoOrigen = origen.getCardContainer();
        if (!columna.getChildren().contains(nodoOrigen)) {
            return;
        }
        columna.getChildren().remove(nodoOrigen);
        int clamped = Math.max(0, Math.min(nuevaPosicion, columna.getChildren().size()));
        columna.getChildren().add(clamped, nodoOrigen);

        List<Integer> idsOrdenDescendente = extraerIdsOrdenColumna(columna);
        aplicarPrioridadVisualColumna(idsOrdenDescendente);
        UiAsyncExecutor.ejecutarVoidAsync(
                () -> pedidoService.reordenarPrioridadKds(idsOrdenDescendente),
                () -> LOGGER.fine("Prioridad KDS actualizada: " + idsOrdenDescendente),
                ex -> LOGGER.log(Level.WARNING, "No se pudo persistir prioridad KDS", ex)
        );
    }

    private void aplicarPrioridadVisualColumna(List<Integer> idsOrdenDescendente) {
        int total = idsOrdenDescendente.size();
        for (int i = 0; i < total; i++) {
            ComandaCardController ctrl = tarjetasActivas.get(idsOrdenDescendente.get(i));
            if (ctrl != null) {
                ctrl.setPrioridad(total - i);
            }
        }
    }

    public List<Integer> extraerIdsOrdenColumna(VBox columna) {
        if (columna == null) {
            return List.of();
        }
        List<Integer> ids = new ArrayList<>();
        for (javafx.scene.Node n : columna.getChildren()) {
            for (ComandaCardController ctrl : tarjetasActivas.values()) {
                if (ctrl.getCardContainer() == n && ctrl.getIdDetallePedido() > 0) {
                    ids.add(ctrl.getIdDetallePedido());
                    break;
                }
            }
        }
        return ids;
    }

    private VBox resolverColumnaPadre(Parent cardNode) {
        for (VBox col : new VBox[]{vboxColPendiente, vboxColEnPreparacion, vboxColListo, vboxColHistorial}) {
            if (col != null && col.getChildren().contains(cardNode)) {
                return col;
            }
        }
        return null;
    }

    public void recalcularContadoresKanban() {
        int cPend = vboxColPendiente != null ? vboxColPendiente.getChildren().size() : 0;
        int cPrep = vboxColEnPreparacion != null ? vboxColEnPreparacion.getChildren().size() : 0;
        int cListo = vboxColListo != null ? vboxColListo.getChildren().size() : 0;
        int cHist = vboxColHistorial != null ? vboxColHistorial.getChildren().size() : 0;
        int totalActivas = cPend + cPrep + cListo;

        if (lblCountPendiente != null) {
            lblCountPendiente.setText(String.valueOf(cPend));
        }
        if (lblCountEnPreparacion != null) {
            lblCountEnPreparacion.setText(String.valueOf(cPrep));
        }
        if (lblCountListo != null) {
            lblCountListo.setText(String.valueOf(cListo));
        }
        if (lblCountHistorial != null) {
            lblCountHistorial.setText(String.valueOf(cHist));
        }
        if (lblContadorActivas != null) {
            lblContadorActivas.setText("Ítems en Cocina: " + totalActivas);
        }
    }

    @FXML
    public void handleSimularComanda(ActionEvent event) {
        LocalDateTime ahora = LocalDateTime.now(ZONA_LIMA);
        List<DetallePedido> demoItems = new ArrayList<>();

        DetallePedido itVerde = new DetallePedido(101, 1, 1, "Combo FastBurger Doble", 2, null, null, "Sin pepinillos · Gaseosa helada");
        itVerde.setNumeroMesa("02");
        itVerde.setEstadoCocina("PENDIENTE");
        itVerde.setEnviadoEn(ahora.minusMinutes(2).minusSeconds(15));
        demoItems.add(itVerde);

        DetallePedido itAmbar = new DetallePedido(102, 2, 2, "Alitas BBQ Picantes x12", 1, null, null, "Extra salsa ranch aparte");
        itAmbar.setNumeroMesa("05");
        itAmbar.setEstadoCocina("EN_PREPARACION");
        itAmbar.setEnviadoEn(ahora.minusMinutes(7).minusSeconds(40));
        demoItems.add(itAmbar);

        DetallePedido itRojo = new DetallePedido(103, 3, 3, "Chaufa Aeropuerto Familiar", 1, null, null, "Urgente · Mesa VIP");
        itRojo.setNumeroMesa("08");
        itRojo.setEstadoCocina("PENDIENTE");
        itRojo.setEnviadoEn(ahora.minusMinutes(12).minusSeconds(30));
        demoItems.add(itRojo);

        DetallePedido itListo = new DetallePedido(104, 4, 4, "Papas Fritas Supremas", 2, null, null, "Para despachar");
        itListo.setNumeroMesa("01");
        itListo.setEstadoCocina("LISTO");
        itListo.setEnviadoEn(ahora.minusMinutes(4).minusSeconds(10));
        demoItems.add(itListo);

        renderizarItemsKds(demoItems, ahora, true);
    }

    private void emitirBeepSonoro() {
        try {
            Toolkit.getDefaultToolkit().beep();
        } catch (RuntimeException e) {
            LOGGER.log(Level.FINE, "Beep sonoro no disponible en entorno headless", e);
        }
    }

    public Map<Integer, ComandaCardController> getTarjetasActivas() {
        return Collections.unmodifiableMap(tarjetasActivas);
    }

    public FlowPane getFlowComandas() {
        return flowComandas;
    }

    public VBox getVboxColPendiente() {
        return vboxColPendiente;
    }

    public VBox getVboxColEnPreparacion() {
        return vboxColEnPreparacion;
    }

    public VBox getVboxColListo() {
        return vboxColListo;
    }

    public VBox getVboxColHistorial() {
        return vboxColHistorial;
    }

    public Label getLblCountPendiente() {
        return lblCountPendiente;
    }

    public Label getLblCountEnPreparacion() {
        return lblCountEnPreparacion;
    }

    /** Pobla directamente tarjetas en el tablero KDS sin consultar BD (pruebas UI v5.2.0). */
    public void aplicarItemsKdsPrueba(List<DetallePedido> items, LocalDateTime ahoraLima, boolean sinAnimacion) {
        renderizarItemsKds(items, ahoraLima, sinAnimacion);
    }

    public Label getLblCountListo() {
        return lblCountListo;
    }

    @Override
    public void detenerRecursos() {
        stopTimers();
    }

    public Animation.Status getAutoSyncTimerStatus() {
        return autoSyncTimer != null ? autoSyncTimer.getStatus() : Animation.Status.STOPPED;
    }

    public List<ComandaCardController> getTarjetasRenderizadas() {
        return List.copyOf(tarjetasRenderizadas);
    }

    public void stopTimers() {
        detenido = true;
        if (autoSyncTimer != null) {
            autoSyncTimer.stop();
        }
        detenerYLimpiarTarjetasActivas();
        ServidorSockets.getInstance().setMensajeListener(null);
    }

    public Label getLblCountHistorial() {
        return lblCountHistorial;
    }
}
