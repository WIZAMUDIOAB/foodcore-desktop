package com.foodcore.controller;

import com.foodcore.api.ApiState;
import com.foodcore.config.AppContainer;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.Producto;
import com.foodcore.model.ProductoModificador;
import com.foodcore.model.ProductoVariante;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.ResultadoPersonalizacion;
import com.foodcore.security.ActorContext;
import com.foodcore.service.AuthService;
import com.foodcore.service.MozoOrdenService;
import com.foodcore.service.PedidoService;
import com.foodcore.service.PersonalizacionProductoService;
import com.foodcore.util.AnimationUtils;
import com.foodcore.util.EmptyStateHelper;
import com.foodcore.util.FormatoPersonalizacionUtil;
import com.foodcore.service.ImpresoraTermicaService;
import com.foodcore.util.ToastService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador de Comanda de Salón (Mozo) rediseñado según SPEC-FOODCORE-v3.0.3 (§4):
 * SplitPane 50%/50%, catálogo rápido en TilePane de 2 columnas con tarjetas legibles
 * (Nombre wrapText bold, Precio en #F05A22 monoespaciado y botón +) y tabla de 5 columnas.
 */
public class MozoOrderController {

    @FXML private Label lblTituloMesa;
    @FXML private Label lblMozo;
    @FXML private TilePane tilePlatos;
    @FXML private TableView<DetallePedido> tblItems;
    @FXML private TableColumn<DetallePedido, String> colPlato;
    @FXML private TableColumn<DetallePedido, Integer> colCantidad;
    @FXML private TableColumn<DetallePedido, String> colPrecio;
    @FXML private TableColumn<DetallePedido, String> colSubtotal;
    @FXML private TableColumn<DetallePedido, String> colNotas;

    @FXML private TextField txtNotaEspecial;
    @FXML private Label lblTotal;
    @FXML private Button btnEnviarCocina;

    private static final Logger LOGGER = Logger.getLogger(MozoOrderController.class.getName());

    private String mesa = "01";
    private Integer idPedidoExistente = null;
    private String tipoPedido = "MESA";
    private String clienteNombre;
    private String clienteTelefono;
    private String clienteDireccion;
    private String clienteReferencia;
    private BigDecimal costoEnvio = BigDecimal.ZERO;
    private final ObservableList<DetallePedido> items = FXCollections.observableArrayList();
    private final AtomicBoolean envioComandaEnCurso = new AtomicBoolean(false);
    private String idempotencyKeyComanda;
    private final PersonalizacionProductoService personalizacionService;
    private final MozoOrdenService mozoOrdenService;
    private final PedidoService pedidoService;

    private record DatosPedidoExistente(List<DetallePedido> detalles, BigDecimal total) {
    }

    public MozoOrderController() {
        this(AppContainer.getDefault().personalizacionProductoService(),
                AppContainer.getDefault().resolve(MozoOrdenService.class),
                AppContainer.getDefault().pedidoService());
    }

    public MozoOrderController(PersonalizacionProductoService personalizacionService,
                               MozoOrdenService mozoOrdenService,
                               PedidoService pedidoService) {
        this.personalizacionService =
                java.util.Objects.requireNonNull(personalizacionService, "personalizacionService no puede ser nulo");
        this.mozoOrdenService =
                java.util.Objects.requireNonNull(mozoOrdenService, "mozoOrdenService no puede ser nulo");
        this.pedidoService = java.util.Objects.requireNonNull(pedidoService, "pedidoService no puede ser nulo");
    }

    public void setNumeroMesa(String mesa) {
        this.mesa = mesa;
        this.tipoPedido = "MESA";
        lblTituloMesa.setText("Comanda de Salón · Mesa " + mesa);
    }

    /**
     * Precarga una orden activa existente fuera del hilo JavaFX vía {@link UiAsyncExecutor}
     * sin bloquear el UI Thread al abrir comandas desde Salón (PR-12 / F-CONC-009).
     */
    public void cargarPedidoExistenteAsync(Pedido pedido) {
        if (pedido == null || pedido.getIdPedido() <= 0) {
            return;
        }
        final int idObj = pedido.getIdPedido();
        this.idPedidoExistente = idObj;
        if (pedido.getNumeroMesa() != null && !pedido.getNumeroMesa().isBlank()) {
            this.mesa = pedido.getNumeroMesa();
        }
        if (lblTituloMesa != null) {
            lblTituloMesa.setText("Comanda #" + idObj + " · Mesa " + this.mesa);
        }
        if (btnEnviarCocina != null) {
            btnEnviarCocina.setDisable(true);
        }
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                List<DetallePedido> detalles = pedidoService.listarDetallesPorPedido(idObj);
                BigDecimal totalActual = pedidoService.calcularTotal(idObj);
                return new DatosPedidoExistente(detalles, totalActual);
            },
            datos -> {
                if (btnEnviarCocina != null) {
                    btnEnviarCocina.setDisable(false);
                }
                List<DetallePedido> dets = datos != null && datos.detalles() != null && !datos.detalles().isEmpty()
                        ? datos.detalles()
                        : (pedido.getDetalles() != null ? pedido.getDetalles() : List.of());
                items.setAll(dets);
                if (tblItems != null) {
                    tblItems.refresh();
                }
                if (datos != null && datos.total() != null && lblTotal != null) {
                    lblTotal.setText("Total: S/ " + datos.total().setScale(2, RoundingMode.HALF_UP));
                } else {
                    calcularTotal();
                }
            },
            ex -> {
                if (btnEnviarCocina != null) {
                    btnEnviarCocina.setDisable(false);
                }
                LOGGER.log(Level.WARNING, "Fallback a detalles en memoria al cargar pedido #" + idObj, ex);
                items.setAll(pedido.getDetalles() != null ? pedido.getDetalles() : List.of());
                if (tblItems != null) {
                    tblItems.refresh();
                }
                calcularTotal();
            }
        );
    }

    /**
     * Precarga una orden activa existente en el modal de Mozo para agregar ítems adicionales
     * mostrando todos los ítems previos y el total acumulado de BD (SPEC-FOODCORE-v4.6.0 §1.1).
     */
    public void cargarPedidoExistente(Pedido pedido) {
        if (pedido == null || pedido.getIdPedido() <= 0) {
            return;
        }
        this.idPedidoExistente = pedido.getIdPedido();
        if (pedido.getNumeroMesa() != null && !pedido.getNumeroMesa().isBlank()) {
            this.mesa = pedido.getNumeroMesa();
        }
        if (lblTituloMesa != null) {
            lblTituloMesa.setText("Comanda #" + this.idPedidoExistente + " · Mesa " + this.mesa);
        }

        List<DetallePedido> detalles = List.of();
        try {
            detalles = pedidoService.listarDetallesPorPedido(this.idPedidoExistente);
        } catch (SQLException ex) {
            LOGGER.log(Level.FINE, "Fallback a detalles en memoria al abrir pedido #" + this.idPedidoExistente, ex);
        }
        if ((detalles == null || detalles.isEmpty()) && pedido.getDetalles() != null) {
            detalles = pedido.getDetalles();
        }
        items.setAll(detalles != null ? detalles : List.of());
        if (tblItems != null) {
            tblItems.refresh();
        }

        try {
            BigDecimal totalActual = pedidoService.calcularTotal(this.idPedidoExistente);
            if (lblTotal != null) {
                lblTotal.setText("Total: S/ " + totalActual.setScale(2, RoundingMode.HALF_UP));
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.FINE, "Fallback a cálculo local al cargar pedido #" + this.idPedidoExistente, ex);
            calcularTotal();
        }
    }

    public void configurarParaLlevar(String correlativo) {
        this.mesa = correlativo != null ? correlativo : "LLEVAR";
        this.tipoPedido = "LLEVAR";
        lblTituloMesa.setText("Pedido Para Llevar · " + this.mesa);
    }

    public void configurarDelivery(String correlativo, String cliente, String tel, String dir, String ref, BigDecimal envio) {
        this.mesa = correlativo != null ? correlativo : "DELIVERY";
        this.tipoPedido = "DELIVERY";
        this.clienteNombre = cliente;
        this.clienteTelefono = tel;
        this.clienteDireccion = dir;
        this.clienteReferencia = ref;
        this.costoEnvio = envio != null ? envio : BigDecimal.ZERO;
        lblTituloMesa.setText("Delivery · " + (cliente != null && !cliente.isBlank() ? cliente : this.mesa) + " (Envío S/ " + this.costoEnvio + ")");
    }

    @FXML
    public void initialize() {
        Usuario u = AuthService.getUsuarioSesionActual();
        if (u != null) {
            lblMozo.setText("Mozo: " + u.getUsername() + " (" + u.getNombreRol() + ")");
        } else {
            lblMozo.setText("Mozo: Turno Activo (Mateo Quispe)");
        }

        EmptyStateHelper.aplicarPlaceholder(tblItems);

        colPlato.setCellValueFactory(c -> new SimpleStringProperty(
                FormatoPersonalizacionUtil.formatearDescripcionItem(c.getValue())));
        colCantidad.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getCantidad()));
        colPrecio.setCellValueFactory(c -> {
            BigDecimal p = c.getValue().getPrecioUnitario();
            return new SimpleStringProperty("S/ " + (p != null ? p.setScale(2, RoundingMode.HALF_UP) : "0.00"));
        });
        if (colSubtotal != null) {
            colSubtotal.setCellValueFactory(c -> {
                BigDecimal sub = c.getValue().getSubtotal();
                return new SimpleStringProperty("S/ " + (sub != null ? sub.setScale(2, RoundingMode.HALF_UP) : "0.00"));
            });
        }
        colNotas.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getNotasPreparacion()));

        tblItems.setItems(items);
        cargarPlatosDisponiblesAsync();
    }

    public void cargarPlatosDisponiblesAsync() {
        if (tilePlatos == null) {
            return;
        }
        UiAsyncExecutor.ejecutarAsync(
            this::consultarPlatosDisponiblesConRespaldo,
            this::renderizarPlatosEnTilePane,
            ex -> {
                if (ApiState.isDemoFallbackEnabled()) {
                    LOGGER.log(Level.WARNING, "Error cargando platos; usando catálogo demo por flag explícito", ex);
                    renderizarPlatosEnTilePane(crearCatalogoDemoRespaldo());
                } else {
                    LOGGER.log(Level.SEVERE, "Error cargando carta real para MozoOrder", ex);
                    renderizarPlatosEnTilePane(List.of());
                    mostrarAlerta("Error de Catálogo",
                            "No se pudo cargar la carta desde la base de datos: "
                                    + (ex != null ? ex.getMessage() : "desconocido"),
                            Alert.AlertType.ERROR);
                }
            }
        );
    }

    public void cargarPlatosDisponiblesSincrono() {
        if (tilePlatos == null) {
            return;
        }
        renderizarPlatosEnTilePane(consultarPlatosDisponiblesConRespaldo());
    }

    private List<Producto> consultarPlatosDisponiblesConRespaldo() {
        List<Producto> productos = mozoOrdenService.listarProductosDisponiblesConOpciones();
        if (productos.isEmpty() && ApiState.isDemoFallbackEnabled()) {
            return crearCatalogoDemoRespaldo();
        }
        return productos;
    }

    private List<Producto> crearCatalogoDemoRespaldo() {
        List<Producto> productos = new ArrayList<>();
        productos.add(new Producto(1, 1, "HAM-01", "Hamburguesa Royal Doble", "", new BigDecimal("24.50"), new BigDecimal("9.50"), true));
        productos.add(new Producto(2, 1, "HAM-02", "Cheese Burger Clásica", "", new BigDecimal("18.00"), new BigDecimal("6.80"), true));
        productos.add(new Producto(3, 2, "ALI-01", "Alitas BBQ Picantes x6", "", new BigDecimal("22.00"), new BigDecimal("8.50"), true));
        productos.add(new Producto(4, 2, "CRIS-01", "Combo Pollo Crispy 3 Pzs", "", new BigDecimal("26.00"), new BigDecimal("10.20"), true));
        productos.add(new Producto(5, 3, "BEB-01", "Limonada Frozen 1L", "", new BigDecimal("14.00"), new BigDecimal("3.50"), true));
        productos.add(new Producto(6, 3, "BEB-02", "Chicha Morada 1L", "", new BigDecimal("12.00"), new BigDecimal("3.00"), true));
        productos.add(new Producto(7, 4, "COM-01", "Papas Fritas Supremas", "", new BigDecimal("11.50"), new BigDecimal("4.00"), true));
        return productos;
    }

    private void renderizarPlatosEnTilePane(List<Producto> productos) {
        if (tilePlatos == null) {
            return;
        }
        tilePlatos.getChildren().clear();
        for (Producto p : productos) {
            HBox card = new HBox(16.0);
            card.setAlignment(Pos.CENTER_LEFT);
            card.setMinWidth(320.0);
            card.setPrefWidth(340.0);
            card.getStyleClass().add("card");
            card.setPadding(new Insets(16.0));

            VBox infoBox = new VBox(4.0);
            infoBox.setMinWidth(0.0);
            infoBox.setPrefWidth(150.0);
            infoBox.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(infoBox, Priority.ALWAYS);

            Label lblNombre = new Label(p.getNombre());
            lblNombre.setMinWidth(0.0);
            lblNombre.setWrapText(true);
            lblNombre.getStyleClass().add("h3");

            String descTexto;
            if (p.isEsCombo()) {
                descTexto = "COMBO · " + (p.getDescripcion() != null && !p.getDescripcion().isBlank()
                        ? p.getDescripcion() : "Paquete promocional");
            } else if (p.tieneOpcionesPersonalizacion()) {
                descTexto = FormatoPersonalizacionUtil.construirResumenOpciones(p);
            } else if (p.getDescripcion() != null && !p.getDescripcion().isBlank()) {
                descTexto = p.getDescripcion();
            } else {
                descTexto = p.getCodigo() != null ? p.getCodigo() : "Plato de carta";
            }
            Label lblDesc = new Label(descTexto);
            lblDesc.setMinWidth(0.0);
            lblDesc.setWrapText(true);
            lblDesc.getStyleClass().add("text-secondary");

            BigDecimal precioVal = p.getPrecioVenta() != null
                    ? p.getPrecioVenta().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            Label lblPrecio = new Label("S/ " + precioVal);
            lblPrecio.getStyleClass().add("price");

            infoBox.getChildren().addAll(lblNombre, lblDesc, lblPrecio);

            Button btnMas = new Button("+ Agregar");
            btnMas.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            btnMas.setFocusTraversable(false);
            btnMas.getStyleClass().add("btn-primary");
            btnMas.setGraphicTextGap(8.0);
            AnimationUtils.attachTactileFeedback(btnMas);
            btnMas.setOnAction(e -> {
                e.consume();
                agregarPlatoAsync(p);
            });

            card.getChildren().addAll(infoBox, btnMas);
            card.setOnMouseClicked(e -> agregarPlatoAsync(p));
            tilePlatos.getChildren().add(card);
        }
    }

    /**
     * Resuelve variantes y modificadores fuera del hilo JavaFX vía {@link UiAsyncExecutor}
     * antes de abrir el diálogo o agregar el plato a la comanda (PR-12 / F-CONC-009).
     */
    public void agregarPlatoAsync(Producto p) {
        if (p == null) {
            return;
        }
        if (p.tieneOpcionesPersonalizacion()) {
            mostrarOpcionesOAgregarPlato(p);
            return;
        }
        UiAsyncExecutor.ejecutarAsync(
            () -> personalizacionService.resolverOpcionesProducto(p),
            this::mostrarOpcionesOAgregarPlato,
            ex -> {
                LOGGER.log(Level.WARNING, "No se pudieron consultar opciones de personalización del producto", ex);
                agregarPlatoPersonalizado(p, null, List.of(), 1, "");
            }
        );
    }

    public void agregarPlato(Producto p) {
        if (p == null) {
            return;
        }
        Producto resuelto = p.tieneOpcionesPersonalizacion() ? p : personalizacionService.resolverOpcionesProducto(p);
        mostrarOpcionesOAgregarPlato(resuelto);
    }

    private void mostrarOpcionesOAgregarPlato(Producto resuelto) {
        if (resuelto == null) {
            return;
        }
        if (resuelto.tieneOpcionesPersonalizacion()) {
            Window owner = tblItems != null && tblItems.getScene() != null
                    ? tblItems.getScene().getWindow()
                    : null;
            Optional<ResultadoPersonalizacion> seleccion =
                    PersonalizacionProductoController.mostrarModal(
                            owner, resuelto, resuelto.getVariantes(), resuelto.getModificadores());
            seleccion.ifPresent(res -> agregarPlatoPersonalizado(
                    res.producto(), res.variante(), res.modificadores(), res.cantidad(), res.notaEspecial()));
            return;
        }
        agregarPlatoPersonalizado(resuelto, null, List.of(), 1, "");
    }

    /**
     * Agrega una línea ya personalizada (variante + modificadores + cantidad) a la comanda del mozo.
     */
    public void agregarPlatoPersonalizado(Producto p,
                                          ProductoVariante variante,
                                          List<ProductoModificador> modificadores,
                                          int cantidad,
                                          String notaEspecial) {
        if (p == null) {
            return;
        }
        int qty = Math.max(1, cantidad);
        List<ProductoModificador> mods = modificadores != null ? List.copyOf(modificadores) : List.of();
        Integer idVariante = variante != null && variante.getIdVariante() > 0 ? variante.getIdVariante() : null;
        String nombreVariante = variante != null ? variante.getNombreVariante() : null;
        String modsTexto = FormatoPersonalizacionUtil.formatearTextoModificadores(mods);
        String nota = notaEspecial != null ? notaEspecial.trim() : "";
        BigDecimal precioUnitario = FormatoPersonalizacionUtil.calcularPrecioUnitario(p, variante, mods);
        BigDecimal subtotal = precioUnitario.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);

        for (DetallePedido dp : items) {
            if (dp.getIdDetallePedido() <= 0) {
                String modsExistentes = FormatoPersonalizacionUtil.normalizarModificadoresDetalle(
                        dp.getModificadoresSeleccionados(), dp.getModificadoresTexto());
                if (FormatoPersonalizacionUtil.mismaPersonalizacion(
                        dp.getIdProducto(), dp.getIdVariante(), modsExistentes, dp.getNotasPreparacion(),
                        p.getIdProducto(), idVariante, modsTexto, nota)) {
                    dp.setCantidad(dp.getCantidad() + qty);
                    dp.setSubtotal(dp.getPrecioUnitario().multiply(BigDecimal.valueOf(dp.getCantidad()))
                            .setScale(2, RoundingMode.HALF_UP));
                    if (tblItems != null) {
                        tblItems.refresh();
                    }
                    calcularTotal();
                    return;
                }
            }
        }
        int idPedidoObjetivo = idPedidoExistente != null ? idPedidoExistente : 0;
        DetallePedido nuevo = new DetallePedido(0, idPedidoObjetivo, p.getIdProducto(), qty, precioUnitario, subtotal, nota);
        nuevo.setNombreProducto(p.getNombre());
        nuevo.setIdVariante(idVariante);
        nuevo.setNombreVariante(nombreVariante);
        nuevo.setModificadoresTexto(modsTexto);
        nuevo.setModificadoresSeleccionados(mods);
        if (p.isEsCombo()) {
            nuevo.setIdCombo(p.getIdCombo());
            nuevo.setComboComponentesTexto(
                    FormatoPersonalizacionUtil.formatearDesgloseComboMultilinea(p.getComboComponentes()));
        }
        items.add(nuevo);
        if (tblItems != null) {
            tblItems.refresh();
        }
        calcularTotal();
    }

    @FXML
    public void handleAumentarCantidad() {
        DetallePedido sel = tblItems.getSelectionModel().getSelectedItem();
        if (sel != null && sel.getIdDetallePedido() <= 0) {
            sel.setCantidad(sel.getCantidad() + 1);
            sel.setSubtotal(sel.getPrecioUnitario().multiply(BigDecimal.valueOf(sel.getCantidad())));
            tblItems.refresh();
            calcularTotal();
        }
    }

    @FXML
    public void handleDisminuirCantidad() {
        DetallePedido sel = tblItems.getSelectionModel().getSelectedItem();
        if (sel != null && sel.getIdDetallePedido() <= 0) {
            if (sel.getCantidad() > 1) {
                sel.setCantidad(sel.getCantidad() - 1);
                sel.setSubtotal(sel.getPrecioUnitario().multiply(BigDecimal.valueOf(sel.getCantidad())));
                tblItems.refresh();
                calcularTotal();
            } else {
                handleQuitarPlato();
            }
        }
    }

    @FXML
    public void handleQuitarPlato() {
        DetallePedido sel = tblItems.getSelectionModel().getSelectedItem();
        if (sel != null && sel.getIdDetallePedido() <= 0) {
            items.remove(sel);
            calcularTotal();
        }
    }

    @FXML
    public void handleNotaRapida(ActionEvent event) {
        Button b = (Button) event.getSource();
        DetallePedido sel = tblItems.getSelectionModel().getSelectedItem();
        if (sel != null) {
            String actual = sel.getNotasPreparacion() != null && !sel.getNotasPreparacion().isEmpty()
                ? sel.getNotasPreparacion() + ", " + b.getText()
                : b.getText();
            sel.setNotasPreparacion(actual);
            tblItems.refresh();
        } else {
            txtNotaEspecial.setText(b.getText());
        }
    }

    @FXML
    public void handleAplicarNota(ActionEvent event) {
        DetallePedido sel = tblItems.getSelectionModel().getSelectedItem();
        if (sel != null && !txtNotaEspecial.getText().trim().isEmpty()) {
            sel.setNotasPreparacion(txtNotaEspecial.getText().trim());
            tblItems.refresh();
            txtNotaEspecial.clear();
        }
    }

    private void calcularTotal() {
        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        for (DetallePedido dp : items) {
            if (dp.getSubtotal() != null) {
                total = total.add(dp.getSubtotal());
            }
        }
        lblTotal.setText("Total: S/ " + total.setScale(2, RoundingMode.HALF_UP));
    }

    public ObservableList<DetallePedido> getItems() {
        return items;
    }

    public Label getLblTotal() {
        return lblTotal;
    }

    public TableView<DetallePedido> getTblItems() {
        return tblItems;
    }

    public Integer getIdPedidoExistente() {
        return idPedidoExistente;
    }

    @FXML
    public void handleEnviarComanda(ActionEvent event) {
        if (!envioComandaEnCurso.compareAndSet(false, true)) {
            return;
        }
        if (items.isEmpty()) {
            envioComandaEnCurso.set(false);
            mostrarAlerta("Atención", "Agregue al menos un plato a la comanda.", Alert.AlertType.WARNING);
            return;
        }

        if (idPedidoExistente != null && idPedidoExistente > 0) {
            List<DetallePedido> nuevosItems = items.stream()
                    .filter(dp -> dp.getIdDetallePedido() <= 0)
                    .toList();
            if (nuevosItems.isEmpty()) {
                envioComandaEnCurso.set(false);
                mostrarAlerta("Atención", "Agregue al menos un plato nuevo para enviar a cocina.", Alert.AlertType.WARNING);
                return;
            }
            if (btnEnviarCocina != null) {
                btnEnviarCocina.setDisable(true);
            }
            final int idObjetivo = idPedidoExistente;
            UiAsyncExecutor.ejecutarAsync(
                () -> {
                    List<DetallePedido> adicionales = new ArrayList<>(nuevosItems);
                    Pedido actualizado = pedidoService.agregarItemsAPedido(idObjetivo, adicionales);
                    BigDecimal totalConfirmado = pedidoService.calcularTotal(idObjetivo);
                    actualizado.setTotal(totalConfirmado);
                    new ImpresoraTermicaService().imprimirComandaPorCategorias(actualizado, adicionales);
                    return actualizado;
                },
                actualizado -> {
                    envioComandaEnCurso.set(false);
                    if (btnEnviarCocina != null) {
                        btnEnviarCocina.setDisable(false);
                    }
                    if (actualizado.getDetalles() != null) {
                        items.setAll(actualizado.getDetalles());
                    }
                    if (tblItems != null) {
                        tblItems.refresh();
                    }
                    BigDecimal tot = actualizado.getTotal() != null
                            ? actualizado.getTotal().setScale(2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                    if (lblTotal != null) {
                        lblTotal.setText("Total: S/ " + tot);
                    }
                    mostrarAlerta("Comanda Actualizada",
                        "Se agregaron los nuevos platos al pedido #" + idObjetivo + " de la Mesa " + mesa + ". Total acumulado: S/ " + tot,
                        Alert.AlertType.INFORMATION);
                    if (lblTotal != null && lblTotal.getScene() != null && lblTotal.getScene().getWindow() instanceof Stage s) {
                        s.close();
                        s.setScene(null);
                    }
                },
                e -> {
                    envioComandaEnCurso.set(false);
                    if (btnEnviarCocina != null) {
                        btnEnviarCocina.setDisable(false);
                    }
                    mostrarAlerta("Error al Enviar", e != null ? e.getMessage() : "desconocido", Alert.AlertType.ERROR);
                }
            );
            return;
        }

        BigDecimal total = BigDecimal.ZERO;
        for (DetallePedido dp : items) {
            total = total.add(dp.getSubtotal());
        }

        final int idUsuario;
        try {
            idUsuario = ActorContext.requireSessionUserId("enviarComandaMozo");
        } catch (RuntimeException exActor) {
            envioComandaEnCurso.set(false);
            mostrarAlerta("Error de Sesión", exActor.getMessage(), Alert.AlertType.ERROR);
            return;
        }
        if (idempotencyKeyComanda == null || idempotencyKeyComanda.isBlank()) {
            idempotencyKeyComanda = UUID.randomUUID().toString();
        }
        Pedido pedido = new Pedido(0, idUsuario, null, mesa, "REGISTRADO", total);
        pedido.setTipoPedido(this.tipoPedido);
        pedido.setClienteNombre(this.clienteNombre);
        pedido.setClienteTelefono(this.clienteTelefono);
        pedido.setClienteDireccion(this.clienteDireccion);
        pedido.setClienteReferencia(this.clienteReferencia);
        pedido.setCostoEnvio(this.costoEnvio);
        pedido.setIdempotencyKey(idempotencyKeyComanda);

        List<DetallePedido> snapshot = new ArrayList<>(items);
        if (btnEnviarCocina != null) {
            btnEnviarCocina.setDisable(true);
        }
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                com.foodcore.offline.SyncWorker worker = com.foodcore.offline.SyncWorker.getInstancia();
                if (worker.isOnline()) {
                    try {
                        Pedido registrado = pedidoService.registrarPedidoYEnviarComanda(pedido, snapshot);
                        new ImpresoraTermicaService().imprimirComandaPorCategorias(registrado, snapshot);
                        return "ONLINE";
                    } catch (Exception ex) {
                        if (esErrorDeConectividad(ex)) {
                            LOGGER.log(Level.WARNING, "Fallo de conectividad al enviar comanda; encolando en outbox local", ex);
                            worker.guardarPedidoEnOutboxLocal(pedido, snapshot);
                            return "OFFLINE_FALLBACK";
                        }
                        throw ex;
                    }
                }
                worker.guardarPedidoEnOutboxLocal(pedido, snapshot);
                return "OFFLINE";
            },
            estado -> {
                idempotencyKeyComanda = null;
                envioComandaEnCurso.set(false);
                if (btnEnviarCocina != null) {
                    btnEnviarCocina.setDisable(false);
                }
                if ("OFFLINE_FALLBACK".equals(estado)) {
                    mostrarAlerta("Modo Offline", "Sin conexión con el servidor. El pedido se guardó localmente en la terminal y se sincronizará automáticamente.", Alert.AlertType.INFORMATION);
                } else if ("OFFLINE".equals(estado)) {
                    mostrarAlerta("Modo Offline", "Terminal desconectada. Pedido encolado en Outbox Local SQLite con éxito.", Alert.AlertType.INFORMATION);
                } else {
                    mostrarAlerta("Comanda Despachada", "La comanda de la Mesa " + mesa + " fue registrada en BD y enviada en tiempo real vía Socket TCP 9090 a Cocina.", Alert.AlertType.INFORMATION);
                }
                if (lblTotal != null && lblTotal.getScene() != null && lblTotal.getScene().getWindow() instanceof Stage s) {
                    s.close();
                    s.setScene(null);
                }
            },
            e -> {
                envioComandaEnCurso.set(false);
                if (btnEnviarCocina != null) {
                    btnEnviarCocina.setDisable(false);
                }
                mostrarAlerta("Error al Enviar", e != null ? e.getMessage() : "desconocido", Alert.AlertType.ERROR);
            }
        );
    }

    boolean isEnvioComandaEnCurso() {
        return envioComandaEnCurso.get();
    }

    void limpiarPedidoParaNuevaComandaPruebas() {
        this.idPedidoExistente = null;
        this.idempotencyKeyComanda = null;
        this.items.clear();
    }

    static boolean esErrorDeConectividad(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof IOException) {
                return true;
            }
            if (cursor instanceof SQLException sqlEx) {
                String state = sqlEx.getSQLState();
                if (state != null && state.startsWith("08")) {
                    return true;
                }
            }
            String msg = cursor.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("communications link failure")
                        || lower.contains("connection refused")
                        || lower.contains("connection timed out")
                        || lower.contains("connect timed out")) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private void mostrarAlerta(String titulo, String mensaje, Alert.AlertType tipo) {
        ToastService.mostrarPorAlertType(tipo, titulo + ": " + mensaje);
    }
}
