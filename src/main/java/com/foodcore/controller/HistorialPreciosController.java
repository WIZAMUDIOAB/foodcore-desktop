package com.foodcore.controller;

import java.util.logging.Level;
import java.util.logging.Logger;


import com.foodcore.config.AppContainer;
import com.foodcore.model.HistorialPrecio;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.service.AuthService;
import com.foodcore.service.FinanzasService;
import com.foodcore.service.HistorialPreciosService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import java.util.stream.Collectors;

public class HistorialPreciosController {

    private static final Logger LOGGER = Logger.getLogger(HistorialPreciosController.class.getName());

    @FXML private TableView<HistorialPrecio> tblHistorial;
    @FXML private TableColumn<HistorialPrecio, String> colFecha;
    @FXML private TableColumn<HistorialPrecio, String> colTipo;
    @FXML private TableColumn<HistorialPrecio, String> colEntidad;
    @FXML private TableColumn<HistorialPrecio, String> colPrecioAnt;
    @FXML private TableColumn<HistorialPrecio, String> colPrecioNuevo;
    @FXML private TableColumn<HistorialPrecio, String> colVariacion;
    @FXML private TableColumn<HistorialPrecio, String> colUsuario;
    @FXML private TableColumn<HistorialPrecio, String> colMotivo;

    @FXML private ComboBox<String> cbFiltroTipo;
    @FXML private TextField txtBuscar;
    @FXML private Label lblTotalRegistros;
    @FXML private Button btnNuevoCambio;
    @FXML private Button btnActualizar;

    @FXML private VBox modalAjuste;
    @FXML private ComboBox<String> cbModalTipo;
    @FXML private TextField txtModalItemNombre;
    @FXML private TextField txtModalPrecioAnt;
    @FXML private TextField txtModalPrecioNuevo;
    @FXML private TextField txtModalMotivo;
    @FXML private Label lblModalAjusteError;

    private final HistorialPreciosService historialPreciosService;
    private final FinanzasService finanzasService;

    private final ObservableList<HistorialPrecio> listaHistorial = FXCollections.observableArrayList();

    public HistorialPreciosController() {
        this(AppContainer.getDefault().resolve(HistorialPreciosService.class),
                AppContainer.getDefault().finanzasService());
    }

    public HistorialPreciosController(HistorialPreciosService historialPreciosService, FinanzasService finanzasService) {
        this.historialPreciosService =
                java.util.Objects.requireNonNull(historialPreciosService, "historialPreciosService");
        this.finanzasService = java.util.Objects.requireNonNull(finanzasService, "finanzasService");
    }

    @FXML
    public void initialize() {
        configurarColumnas();
        configurarFiltros();
        cargarHistorialAsync();
    }

    private void configurarColumnas() {
        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
        colFecha.setCellValueFactory(h -> new SimpleStringProperty(h.getValue().getFechaCambio() != null ? h.getValue().getFechaCambio().format(dtf) : "-"));
        colTipo.setCellValueFactory(h -> new SimpleStringProperty(h.getValue().getTipoEntidad()));
        colEntidad.setCellValueFactory(h -> new SimpleStringProperty(h.getValue().getNombreEntidad()));
        colPrecioAnt.setCellValueFactory(h -> new SimpleStringProperty(String.format(Locale.US, "S/ %.2f", h.getValue().getPrecioAnterior())));
        colPrecioNuevo.setCellValueFactory(h -> new SimpleStringProperty(String.format(Locale.US, "S/ %.2f", h.getValue().getPrecioNuevo())));
        colVariacion.setCellValueFactory(h -> {
            BigDecimal var = h.getValue().getVariacionPorcentual();
            String prefix = var.compareTo(BigDecimal.ZERO) >= 0 ? "+" : "";
            return new SimpleStringProperty(prefix + String.format(Locale.US, "%.1f%%", var));
        });
        colUsuario.setCellValueFactory(h -> new SimpleStringProperty(h.getValue().getNombreUsuario()));
        colMotivo.setCellValueFactory(h -> new SimpleStringProperty(h.getValue().getMotivo()));
        tblHistorial.setItems(listaHistorial);
    }

    private void configurarFiltros() {
        cbFiltroTipo.setItems(FXCollections.observableArrayList("TODOS", "PRODUCTO", "INSUMO"));
        cbFiltroTipo.setValue("TODOS");
        cbFiltroTipo.setOnAction(e -> cargarHistorialAsync());

        cbModalTipo.setItems(FXCollections.observableArrayList("PRODUCTO", "INSUMO"));
        cbModalTipo.setValue("PRODUCTO");

        txtBuscar.textProperty().addListener((obs, oldV, newV) -> {
            if (newV == null || newV.isBlank()) {
                cargarHistorialAsync();
            } else {
                String f = newV.toLowerCase().trim();
                List<HistorialPrecio> filtrados = listaHistorial.stream()
                        .filter(h -> h.getNombreEntidad().toLowerCase().contains(f) || h.getMotivo().toLowerCase().contains(f))
                        .collect(Collectors.toList());
                tblHistorial.setItems(FXCollections.observableArrayList(filtrados));
            }
        });
    }

    public void cargarHistorialAsync() {
        final String filtroTipo = cbFiltroTipo.getValue();
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                List<HistorialPrecio> todos = historialPreciosService.listarHistorial();
                if (filtroTipo != null && !"TODOS".equals(filtroTipo)) {
                    return todos.stream()
                        .filter(h -> filtroTipo.equalsIgnoreCase(h.getTipoEntidad()))
                        .collect(Collectors.toList());
                }
                return todos;
            },
            todos -> {
                listaHistorial.setAll(todos);
                tblHistorial.setItems(listaHistorial);
                lblTotalRegistros.setText(listaHistorial.size() + " Modificaciones");
            },
            ex -> LOGGER.log(Level.WARNING, "Error al cargar historial precios", ex)
        );
    }

    public void cargarHistorialSincrono() {
        cargarHistorialAsync();
    }

    @FXML
    public void handleAbrirModalAjuste() {
        cbModalTipo.setValue("PRODUCTO");
        txtModalItemNombre.clear();
        txtModalPrecioAnt.clear();
        txtModalPrecioNuevo.clear();
        txtModalMotivo.clear();
        lblModalAjusteError.setText("");
        modalAjuste.setVisible(true);
    }

    @FXML
    public void handleCerrarModalAjuste() {
        modalAjuste.setVisible(false);
    }

    @FXML
    public void handleGuardarAjuste() {
        String tipo = cbModalTipo.getValue();
        String nombre = txtModalItemNombre.getText().trim();
        String motivo = txtModalMotivo.getText().trim();

        if (nombre.isEmpty()) {
            lblModalAjusteError.setText("Debe ingresar el nombre del ítem");
            return;
        }
        if (motivo.length() < 5) {
            lblModalAjusteError.setText("El motivo es obligatorio (mínimo 5 caracteres)");
            return;
        }

        BigDecimal pAnt;
        BigDecimal pNuevo;
        try {
            String antTexto = txtModalPrecioAnt.getText() != null
                    ? txtModalPrecioAnt.getText().trim().replace(',', '.')
                    : "";
            String nuevoTexto = txtModalPrecioNuevo.getText() != null
                    ? txtModalPrecioNuevo.getText().trim().replace(',', '.')
                    : "";
            pAnt = new BigDecimal(antTexto).setScale(4, RoundingMode.HALF_UP);
            pNuevo = new BigDecimal(nuevoTexto).setScale(4, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            lblModalAjusteError.setText("Ingrese valores numéricos válidos para precios");
            return;
        }

        final String tipoFinal = tipo;
        final String nombreFinal = nombre;
        final BigDecimal pAntFinal = pAnt;
        final BigDecimal pNuevoFinal = pNuevo;
        final String motivoFinal = motivo;
        final int idUsuario = AuthService.getUsuarioSesionActual() != null ? AuthService.getUsuarioSesionActual().getIdUsuario() : 1;
        final String usuario = AuthService.getUsuarioSesionActual() != null ? AuthService.getUsuarioSesionActual().getUsername() : "admin";

        lblModalAjusteError.setText("");
        UiAsyncExecutor.ejecutarVoidAsync(
            () -> {
                int idEntidad = resolverIdEntidadParaAjuste(tipoFinal, nombreFinal, historialPreciosService);
                finanzasService.registrarCambioPrecioConMotivo(
                        tipoFinal, idEntidad, nombreFinal, pAntFinal, pNuevoFinal, idUsuario, usuario, motivoFinal);
            },
            () -> {
                modalAjuste.setVisible(false);
                cargarHistorialAsync();
            },
            error -> {
                LOGGER.log(Level.SEVERE, "Error al guardar ajuste de precio", error);
                lblModalAjusteError.setText("Error al guardar: " + (error != null ? error.getMessage() : "desconocido"));
            }
        );
    }

    static int resolverIdEntidadParaAjuste(String tipoFinal, String nombreFinal,
                                           HistorialPreciosService servicio) throws java.sql.SQLException {
        HistorialPreciosService.CatalogoPreciosData catalogo = servicio.listarCatalogosPrecios();
        if ("PRODUCTO".equalsIgnoreCase(tipoFinal)) {
            List<Producto> prods = catalogo.productos();
            for (Producto prod : prods) {
                if (prod.getNombre() != null && prod.getNombre().equalsIgnoreCase(nombreFinal)) {
                    return prod.getIdProducto();
                }
            }
            if (!prods.isEmpty()) {
                return prods.get(0).getIdProducto();
            }
        } else {
            List<Insumo> ins = catalogo.insumos();
            for (Insumo in : ins) {
                if (in.getNombre() != null && in.getNombre().equalsIgnoreCase(nombreFinal)) {
                    return (int) in.getIdInsumo();
                }
            }
            if (!ins.isEmpty()) {
                return (int) ins.get(0).getIdInsumo();
            }
        }
        throw new IllegalStateException(
                "No existe entidad válida en catálogo para registrar ajuste de precio (" + tipoFinal + ": " + nombreFinal + ").");
    }
}
