package com.foodcore.controller;

import com.foodcore.model.Pedido;
import com.foodcore.service.DeliveryGestionService;
import com.foodcore.service.DeliveryGestionService.ItemCatalogoDelivery;
import com.foodcore.service.DeliveryGestionService.ItemDeliverySolicitud;
import com.foodcore.util.AnimationUtils;
import com.foodcore.util.DialogService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador de Tablero de Entregas y Delivery conforme a SPEC-FOODCORE-v1.3-ENTERPRISE (§3.3).
 * Muestra pedidos en ruta (PENDIENTE, EN_COCINA, EN_CAMINO, ENTREGADO) y asigna repartidores.
 */
public class DeliveryController {

    private static final Logger LOGGER = Logger.getLogger(DeliveryController.class.getName());
    private static final int LIMITE_PEDIDOS_DELIVERY = 50;

    private final DeliveryGestionService deliveryService;

    public DeliveryController() {
        this(new DeliveryGestionService());
    }

    public DeliveryController(DeliveryGestionService deliveryService) {
        this.deliveryService = Objects.requireNonNull(deliveryService, "DeliveryGestionService requerido");
    }

    @FXML private StackPane rootDeliveryStack;
    @FXML private Label lblContadorBadge;
    @FXML private Button btnNuevoDeliveryDirecto;
    @FXML private Button btnActualizarTablero;
    @FXML private TextField txtRepartidor;
    @FXML private Button btnAsignarRepartidor;
    @FXML private Button btnPasarEnCamino;
    @FXML private Button btnMarcarEntregado;

    @FXML private TableView<Pedido> tblDelivery;
    @FXML private TableColumn<Pedido, String> colIdPedido;
    @FXML private TableColumn<Pedido, String> colEstado;
    @FXML private TableColumn<Pedido, String> colCliente;
    @FXML private TableColumn<Pedido, String> colTelefono;
    @FXML private TableColumn<Pedido, String> colDireccion;
    @FXML private TableColumn<Pedido, String> colEnvio;
    @FXML private TableColumn<Pedido, String> colTotal;
    @FXML private TableColumn<Pedido, String> colRepartidor;

    private final ObservableList<Pedido> listaPedidosDelivery = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        AnimationUtils.attachTactileFeedback(btnNuevoDeliveryDirecto);
        AnimationUtils.attachTactileFeedback(btnActualizarTablero);
        AnimationUtils.attachTactileFeedback(btnAsignarRepartidor);
        AnimationUtils.attachTactileFeedback(btnPasarEnCamino);
        AnimationUtils.attachTactileFeedback(btnMarcarEntregado);

        configurarColumnas();
        cargarPedidosDelivery();
    }

    private void configurarColumnas() {
        colIdPedido.setCellValueFactory(c -> new SimpleStringProperty("#" + c.getValue().getIdPedido()));
        colEstado.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getEstado()));
        colCliente.setCellValueFactory(c -> new SimpleStringProperty(
            c.getValue().getClienteNombre() != null ? c.getValue().getClienteNombre() : "Cliente General"
        ));
        colTelefono.setCellValueFactory(c -> new SimpleStringProperty(
            c.getValue().getClienteTelefono() != null ? c.getValue().getClienteTelefono() : "-"
        ));
        colDireccion.setCellValueFactory(c -> {
            String dir = c.getValue().getClienteDireccion() != null ? c.getValue().getClienteDireccion() : "-";
            String ref = c.getValue().getClienteReferencia();
            return new SimpleStringProperty(ref != null && !ref.isBlank() ? dir + " (" + ref + ")" : dir);
        });
        colEnvio.setCellValueFactory(c -> new SimpleStringProperty(
            "S/ " + (c.getValue().getCostoEnvio() != null ? c.getValue().getCostoEnvio() : BigDecimal.ZERO)
        ));
        colTotal.setCellValueFactory(c -> new SimpleStringProperty(
            "S/ " + (c.getValue().getTotal() != null ? c.getValue().getTotal() : BigDecimal.ZERO)
        ));
        colRepartidor.setCellValueFactory(c -> new SimpleStringProperty(
            c.getValue().getRepartidor() != null && !c.getValue().getRepartidor().isBlank()
                ? c.getValue().getRepartidor()
                : "Sin Asignar"
        ));

        // Badges visuales por estado de entrega
        colEstado.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(item);
                switch (item.toUpperCase()) {
                    case "ENTREGADO", "LISTO" -> badge.getStyleClass().add("badge-pill-success");
                    case "EN_CAMINO", "EN_RUTA" -> badge.getStyleClass().add("badge-pill-warning");
                    case "EN_PREPARACION", "EN_COCINA", "PENDIENTE", "REGISTRADO" -> badge.getStyleClass().add("badge-pill-accent");
                    default -> badge.getStyleClass().add("badge-pill-neutral");
                }
                setGraphic(badge);
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            }
        });

        tblDelivery.setItems(listaPedidosDelivery);
    }

    public void cargarPedidosDeliverySincrono() {
        List<Pedido> pedidos;
        try {
            pedidos = deliveryService.listarPedidosDeliveryRecientes(LIMITE_PEDIDOS_DELIVERY);
        } catch (java.sql.SQLException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Error al cargar pedidos delivery sincrónicamente: " + e.getMessage());
            pedidos = List.of();
        }

        listaPedidosDelivery.setAll(pedidos);
        if (lblContadorBadge != null) {
            lblContadorBadge.setText(pedidos.size() + " ACTIVOS");
        }
    }

    public void cargarPedidosDelivery() {
        UiAsyncExecutor.ejecutarAsync(
            () -> deliveryService.listarPedidosDeliveryRecientes(LIMITE_PEDIDOS_DELIVERY),
            pedidos -> {
                listaPedidosDelivery.setAll(pedidos);
                if (lblContadorBadge != null) {
                    lblContadorBadge.setText(pedidos.size() + " ACTIVOS");
                }
            },
            e -> LOGGER.log(Level.FINE, "Error cargando pedidos delivery", e)
        );
    }

    @FXML
    public void handleCrearDelivery(ActionEvent event) {
        StackPane backdrop = new StackPane();
        backdrop.getStyleClass().add("modal-backdrop");

        TextField txtNom = new TextField();
        txtNom.setPromptText("Ej. Lucía Ramos");
        TextField txtTel = new TextField();
        txtTel.setPromptText("Ej. 981234567");
        TextField txtDir = new TextField();
        txtDir.setPromptText("Ej. Calle Los Pinos 230");
        TextField txtRef = new TextField();
        txtRef.setPromptText("Ej. Frente al parque");

        TextField txtBuscarPlato = new TextField();
        txtBuscarPlato.setPromptText("Buscar platillo o combo por nombre...");
        ComboBox<ItemCatalogoDelivery> cmbCatalogo = new ComboBox<>();
        cmbCatalogo.setMaxWidth(Double.MAX_VALUE);
        cmbCatalogo.setPromptText("Cargando catálogo disponible...");
        HBox.setHgrow(cmbCatalogo, Priority.ALWAYS);

        Spinner<Integer> spCantidad = new Spinner<>(1, 50, 1);
        spCantidad.setPrefWidth(78.0);
        Button btnAgregarItem = new Button("+ Agregar");
        btnAgregarItem.getStyleClass().add("btn-secondary");

        List<ItemCatalogoDelivery> catalogoCompleto = new ArrayList<>();
        ObservableList<ItemDeliverySolicitud> itemsSeleccionados = FXCollections.observableArrayList();
        ListView<ItemDeliverySolicitud> lvItemsSeleccionados = new ListView<>(itemsSeleccionados);
        lvItemsSeleccionados.setPrefHeight(135.0);
        lvItemsSeleccionados.setPlaceholder(new Label("Agregue al menos un platillo o combo del catálogo."));

        TextField txtEnvio = new TextField("5.00");
        txtEnvio.setPromptText("Costo envío (sin IGV)");
        TextField txtTotal = new TextField("5.00");
        txtTotal.setEditable(false);

        Runnable recalcularTotal = () -> {
            BigDecimal envio = parsearMontoSeguro(txtEnvio.getText());
            BigDecimal totalCalc = DeliveryGestionService.calcularTotalDelivery(itemsSeleccionados, envio);
            txtTotal.setText(totalCalc.toPlainString());
        };
        txtEnvio.textProperty().addListener((obs, oldV, newV) -> recalcularTotal.run());

        lvItemsSeleccionados.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ItemDeliverySolicitud item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label lbl = new Label(item.cantidad() + "x " + item.nombreProducto()
                        + "  (S/ " + item.subtotal() + ")");
                lbl.getStyleClass().add("text-body-strong");
                HBox.setHgrow(lbl, Priority.ALWAYS);
                lbl.setMaxWidth(Double.MAX_VALUE);
                Button btnQuitar = new Button("Quitar");
                btnQuitar.getStyleClass().add("btn-secondary");
                btnQuitar.setOnAction(ev -> {
                    itemsSeleccionados.remove(item);
                    recalcularTotal.run();
                });
                HBox row = new HBox(8.0, lbl, btnQuitar);
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });

        txtBuscarPlato.textProperty().addListener((obs, oldV, newV) -> {
            String filtro = newV != null ? newV.trim().toLowerCase(Locale.ROOT) : "";
            List<ItemCatalogoDelivery> filtrados = catalogoCompleto.stream()
                    .filter(it -> filtro.isEmpty()
                            || (it.nombre() != null && it.nombre().toLowerCase(Locale.ROOT).contains(filtro)))
                    .toList();
            cmbCatalogo.setItems(FXCollections.observableArrayList(filtrados));
            if (!filtrados.isEmpty()) {
                cmbCatalogo.getSelectionModel().selectFirst();
            }
        });

        btnAgregarItem.setOnAction(ev -> {
            ItemCatalogoDelivery sel = cmbCatalogo.getValue();
            if (sel == null) {
                AnimationUtils.mostrarToast(rootDeliveryStack, "Seleccione un platillo del catálogo.", true);
                return;
            }
            int cant = spCantidad.getValue() != null ? spCantidad.getValue() : 1;
            int idxExistente = -1;
            for (int i = 0; i < itemsSeleccionados.size(); i++) {
                ItemDeliverySolicitud ex = itemsSeleccionados.get(i);
                if (ex.idProducto() == sel.idProducto() && Objects.equals(ex.idCombo(), sel.idCombo())) {
                    idxExistente = i;
                    break;
                }
            }
            if (idxExistente >= 0) {
                ItemDeliverySolicitud prev = itemsSeleccionados.get(idxExistente);
                itemsSeleccionados.set(idxExistente, new ItemDeliverySolicitud(
                        prev.idProducto(),
                        prev.idCombo(),
                        prev.nombreProducto(),
                        prev.cantidad() + cant,
                        prev.precioUnitario(),
                        prev.notasPreparacion(),
                        prev.comboComponentesTexto()));
            } else {
                itemsSeleccionados.add(new ItemDeliverySolicitud(
                        sel.idProducto(),
                        sel.idCombo(),
                        sel.nombre(),
                        cant,
                        sel.precioNormalizado(),
                        "",
                        sel.descripcionComponentes()));
            }
            spCantidad.getValueFactory().setValue(1);
            recalcularTotal.run();
        });

        UiAsyncExecutor.ejecutarAsync(
            deliveryService::listarCatalogoDelivery,
            catalogo -> {
                catalogoCompleto.clear();
                if (catalogo != null) {
                    catalogoCompleto.addAll(catalogo);
                }
                cmbCatalogo.setItems(FXCollections.observableArrayList(catalogoCompleto));
                if (!catalogoCompleto.isEmpty()) {
                    cmbCatalogo.getSelectionModel().selectFirst();
                } else {
                    cmbCatalogo.setPromptText("Sin platillos disponibles");
                }
            },
            ex -> LOGGER.log(Level.WARNING, "Error cargando catálogo Delivery", ex)
        );

        HBox filaSelectorPlato = new HBox(8.0, cmbCatalogo, spCantidad, btnAgregarItem);
        filaSelectorPlato.setAlignment(Pos.CENTER_LEFT);

        Button btnCancelar = new Button("Cancelar");
        btnCancelar.setOnAction(ev -> rootDeliveryStack.getChildren().remove(backdrop));

        Button btnGuardar = new Button("Confirmar y Enviar a Cocina");
        btnGuardar.setOnAction(ev -> {
            final BigDecimal envioVal;
            try {
                envioVal = new BigDecimal(txtEnvio.getText().trim()).setScale(2, RoundingMode.HALF_UP);
                if (envioVal.compareTo(BigDecimal.ZERO) < 0) {
                    throw new NumberFormatException("Envío negativo");
                }
            } catch (NumberFormatException ex) {
                AnimationUtils.mostrarToast(rootDeliveryStack, "Ingrese un costo de envío válido.", true);
                return;
            }
            if (itemsSeleccionados.isEmpty()) {
                AnimationUtils.mostrarToast(rootDeliveryStack,
                        "Agregue al menos un platillo o combo al pedido Delivery.", true);
                return;
            }
            final String nombre = txtNom.getText();
            final String tel = txtTel.getText();
            final String dir = txtDir.getText();
            final String ref = txtRef.getText();
            final List<ItemDeliverySolicitud> snapshotItems = new ArrayList<>(itemsSeleccionados);
            btnGuardar.setDisable(true);
            UiAsyncExecutor.ejecutarAsync(
                () -> deliveryService.registrarDeliveryConItems(nombre, tel, dir, ref, envioVal, snapshotItems),
                creado -> {
                    btnGuardar.setDisable(false);
                    rootDeliveryStack.getChildren().remove(backdrop);
                    AnimationUtils.mostrarToast(
                            rootDeliveryStack,
                            "Pedido Delivery #" + creado.getIdPedido() + " enviado a Cocina (KDS).",
                            false);
                    cargarPedidosDelivery();
                },
                ex -> {
                    btnGuardar.setDisable(false);
                    AnimationUtils.mostrarToast(
                            rootDeliveryStack,
                            "Error: " + (ex != null ? ex.getMessage() : "desconocido"),
                            true);
                }
            );
        });

        javafx.scene.control.Label lblSelectorPlato = new javafx.scene.control.Label("Seleccionar Platillo y Cantidad");
        lblSelectorPlato.getStyleClass().add("label-form");
        VBox bloqueSelectorPlato = new VBox(8.0, lblSelectorPlato, filaSelectorPlato);

        HBox footer = DialogService.construirFooterModal(btnCancelar, btnGuardar);
        VBox card = DialogService.construirModalFormulario(
                640.0,
                "Registrar Pedido Delivery",
                "Seleccione platillos del catálogo para despachar directamente a Cocina (KDS).",
                List.of(
                        DialogService.construirFilaDobleModal(
                                DialogService.construirCampoModal("Nombre del Cliente *", txtNom),
                                DialogService.construirCampoModal("Teléfono / WhatsApp", txtTel)),
                        DialogService.construirFilaDobleModal(
                                DialogService.construirCampoModal("Dirección de Entrega *", txtDir),
                                DialogService.construirCampoModal("Referencia", txtRef)),
                        DialogService.construirCampoModal("Buscar Platillo / Combo", txtBuscarPlato),
                        bloqueSelectorPlato,
                        DialogService.construirCampoModal("Ítems del Pedido Delivery", lvItemsSeleccionados),
                        DialogService.construirFilaDobleModal(
                                DialogService.construirCampoModal("Costo Envío (S/)", txtEnvio),
                                DialogService.construirCampoModal("Total Calculado (S/)", txtTotal))),
                footer);
        backdrop.getChildren().add(card);
        AnimationUtils.animateModalEnter(card);
        rootDeliveryStack.getChildren().add(backdrop);
        rootDeliveryStack.applyCss();
        rootDeliveryStack.layout();
    }

    private static BigDecimal parsearMontoSeguro(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        try {
            BigDecimal val = new BigDecimal(raw.trim().replace(',', '.'));
            return val.compareTo(BigDecimal.ZERO) < 0
                    ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                    : val.setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
    }

    @FXML
    public void handleAsignarRepartidor(ActionEvent event) {
        Pedido sel = tblDelivery.getSelectionModel().getSelectedItem();
        String rep = txtRepartidor.getText() != null ? txtRepartidor.getText().trim() : "";
        if (sel == null || rep.isBlank()) {
            AnimationUtils.mostrarToast(rootDeliveryStack, "Seleccione un pedido e ingrese el nombre del repartidor.", true);
            return;
        }
        actualizarEstadoYRepartidor(sel.getIdPedido(), sel.getEstado(), rep);
        txtRepartidor.clear();
    }

    @FXML
    public void handlePasarEnCamino(ActionEvent event) {
        Pedido sel = tblDelivery.getSelectionModel().getSelectedItem();
        if (sel == null) {
            AnimationUtils.mostrarToast(rootDeliveryStack, "Seleccione un pedido del tablero.", true);
            return;
        }
        actualizarEstadoYRepartidor(sel.getIdPedido(), "EN_CAMINO", sel.getRepartidor());
    }

    @FXML
    public void handleMarcarEntregado(ActionEvent event) {
        Pedido sel = tblDelivery.getSelectionModel().getSelectedItem();
        if (sel == null) {
            AnimationUtils.mostrarToast(rootDeliveryStack, "Seleccione un pedido del tablero.", true);
            return;
        }
        actualizarEstadoYRepartidor(sel.getIdPedido(), "ENTREGADO", sel.getRepartidor());
    }

    private void actualizarEstadoYRepartidor(int idPedido, String nuevoEstado, String repartidor) {
        final String repVal = repartidor != null ? repartidor : "";
        UiAsyncExecutor.ejecutarVoidAsync(
            () -> deliveryService.actualizarEstadoYRepartidor(idPedido, nuevoEstado, repVal),
            () -> {
                AnimationUtils.mostrarToast(rootDeliveryStack, "Pedido #" + idPedido + " actualizado a " + nuevoEstado, false);
                cargarPedidosDelivery();
            },
            ex -> AnimationUtils.mostrarToast(
                    rootDeliveryStack,
                    "Error al actualizar pedido: " + (ex != null ? ex.getMessage() : "desconocido"),
                    true)
        );
    }

    public ObservableList<Pedido> getListaPedidosDelivery() {
        return listaPedidosDelivery;
    }
}
