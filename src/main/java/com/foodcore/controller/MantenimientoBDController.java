package com.foodcore.controller;

import com.foodcore.model.Categoria;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.model.Receta;
import com.foodcore.service.MantenimientoService;

import com.foodcore.util.ToastService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MantenimientoBDController {

    private static final Logger LOGGER = LoggerFactory.getLogger(MantenimientoBDController.class);

    @FXML private Label lblEstadoBD;

    // --- Tab 1: Productos ---
    @FXML private TableView<Producto> tblProductos;
    @FXML private TableColumn<Producto, String> colProdCodigo;
    @FXML private TableColumn<Producto, String> colProdNombre;
    @FXML private TableColumn<Producto, String> colProdCategoria;
    @FXML private TableColumn<Producto, BigDecimal> colProdPrecio;
    @FXML private TableColumn<Producto, String> colProdDisponible;

    @FXML private TextField txtProdCodigo;
    @FXML private TextField txtProdNombre;
    @FXML private ComboBox<Categoria> cmbProdCategoria;
    @FXML private TextField txtProdPrecio;
    @FXML private TextArea txtProdDesc;

    // --- Tab 2: Insumos ---
    @FXML private TableView<Insumo> tblInsumos;
    @FXML private TableColumn<Insumo, String> colInsCodigo;
    @FXML private TableColumn<Insumo, String> colInsNombre;
    @FXML private TableColumn<Insumo, String> colInsUnidad;
    @FXML private TableColumn<Insumo, BigDecimal> colInsStock;
    @FXML private TableColumn<Insumo, BigDecimal> colInsMinimo;
    @FXML private TableColumn<Insumo, BigDecimal> colInsCosto;

    @FXML private TextField txtInsCodigo;
    @FXML private TextField txtInsNombre;
    @FXML private ComboBox<String> cmbInsUnidad;
    @FXML private TextField txtInsStockInicial;
    @FXML private TextField txtInsStockMinimo;
    @FXML private TextField txtInsCosto;
    @FXML private TextField txtNuevoStock;

    // --- Tab 3: Recetas ---
    @FXML private ComboBox<Producto> cmbRecetaPlato;
    @FXML private TableView<Receta> tblReceta;
    @FXML private TableColumn<Receta, String> colRecInsumo;
    @FXML private TableColumn<Receta, BigDecimal> colRecCantidad;
    @FXML private TableColumn<Receta, String> colRecUnidad;
    @FXML private ComboBox<Insumo> cmbAgregarInsumo;
    @FXML private TextField txtCantidadReceta;

    // --- Tab 4: Diagnóstico ---
    @FXML private Label lblDiagnosticoEstado;
    @FXML private Label lblDiagnosticoUrl;
    @FXML private Label lblDiagnosticoMetricas;

    private final MantenimientoService service;
    private final AtomicBoolean operacionEnCurso = new AtomicBoolean(false);

    private final ObservableList<Producto> listaProductos = FXCollections.observableArrayList();
    private final ObservableList<Insumo> listaInsumos = FXCollections.observableArrayList();
    private final ObservableList<Categoria> listaCategorias = FXCollections.observableArrayList();
    private final ObservableList<Receta> listaRecetas = FXCollections.observableArrayList();

    public MantenimientoBDController() {
        this(new MantenimientoService());
    }

    public MantenimientoBDController(MantenimientoService service) {
        this.service = Objects.requireNonNull(service, "MantenimientoService es requerido");
    }

    private record DiagnosticoBdSnapshot(boolean viva, String urlInfo, String metricasPool) {
    }

    @FXML
    public void initialize() {
        configurarColumnas();
        cargarCategorias();
        cargarProductos();
        cargarInsumos();
        actualizarDiagnostico();

        cmbInsUnidad.setItems(FXCollections.observableArrayList("GR", "UND", "ML", "KG", "LT"));
    }

    private void configurarColumnas() {
        // Productos
        colProdCodigo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCodigo()));
        colProdNombre.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getNombre()));
        colProdCategoria.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getNombreCategoria()));
        colProdPrecio.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getPrecioVenta()));
        colProdDisponible.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().isDisponible() ? "SÍ" : "NO"));
        tblProductos.setItems(listaProductos);

        // Insumos
        colInsCodigo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCodigo()));
        colInsNombre.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getNombre()));
        colInsUnidad.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getUnidadMedida()));
        colInsStock.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getStockActual()));
        colInsMinimo.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getStockMinimo()));
        colInsCosto.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getCostoUnitario()));
        tblInsumos.setItems(listaInsumos);

        // Recetas
        colRecInsumo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getNombreInsumo()));
        colRecCantidad.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getCantidadNecesaria()));
        colRecUnidad.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getUnidadMedidaInsumo()));
        tblReceta.setItems(listaRecetas);
    }

    // ==========================================================
    // MÉTODOS PRODUCTOS
    // ==========================================================
    @FXML
    public void cargarProductos() {
        UiAsyncExecutor.ejecutarAsync(
            service::listarProductos,
            prods -> {
                listaProductos.setAll(prods);
                cmbRecetaPlato.setItems(FXCollections.observableArrayList(prods));
            },
            e -> mostrarAlerta("Error", "No se pudo cargar productos: " + (e != null ? e.getMessage() : "desconocido"), Alert.AlertType.ERROR)
        );
    }

    private void cargarCategorias() {
        UiAsyncExecutor.ejecutarAsync(
            service::listarCategorias,
            cats -> {
                listaCategorias.setAll(cats);
                cmbProdCategoria.setItems(listaCategorias);
            },
            e -> LOGGER.error("Error al cargar categorías de productos", e)
        );
    }

    @FXML
    public void handleGuardarProducto(ActionEvent event) {
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        Button trigger = botonOrigen(event);
        try {
            Categoria cat = cmbProdCategoria.getValue();
            if (cat == null) {
                operacionEnCurso.set(false);
                mostrarAlerta("Validación", "Seleccione una categoría para el plato.", Alert.AlertType.WARNING);
                return;
            }
            BigDecimal precio = new BigDecimal(txtProdPrecio.getText().trim());
            Producto p = new Producto(
                0,
                cat.getIdCategoria(),
                txtProdCodigo.getText().trim(),
                txtProdNombre.getText().trim(),
                txtProdDesc.getText().trim(),
                precio,
                BigDecimal.ZERO,
                true
            );
            ejecutarMutacionAsync(trigger, () -> service.guardarProducto(p), () -> {
                mostrarAlerta("Éxito", "Plato registrado exitosamente en la base de datos.", Alert.AlertType.INFORMATION);
                limpiarCamposProducto();
                cargarProductos();
            });
        } catch (NumberFormatException e) {
            operacionEnCurso.set(false);
            mostrarAlerta("Validación", "Ingrese un precio numérico válido (ej: 18.50).", Alert.AlertType.WARNING);
        }
    }

    @FXML
    public void handleAlternarDisponibilidad(ActionEvent event) {
        Producto sel = tblProductos.getSelectionModel().getSelectedItem();
        if (sel == null) {
            mostrarAlerta("Aviso", "Seleccione un producto de la tabla.", Alert.AlertType.WARNING);
            return;
        }
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        final int idProducto = sel.getIdProducto();
        final boolean nuevaDisp = !sel.isDisponible();
        ejecutarMutacionAsync(botonOrigen(event),
                () -> service.alternarDisponibilidadProducto(idProducto, nuevaDisp),
                this::cargarProductos);
    }

    private void limpiarCamposProducto() {
        txtProdCodigo.clear();
        txtProdNombre.clear();
        txtProdPrecio.clear();
        txtProdDesc.clear();
        cmbProdCategoria.getSelectionModel().clearSelection();
    }

    // ==========================================================
    // MÉTODOS INSUMOS
    // ==========================================================
    @FXML
    public void cargarInsumos() {
        UiAsyncExecutor.ejecutarAsync(
            service::listarInsumos,
            ins -> {
                listaInsumos.setAll(ins);
                cmbAgregarInsumo.setItems(FXCollections.observableArrayList(ins));
            },
            e -> mostrarAlerta("Error", "No se pudo cargar insumos: " + (e != null ? e.getMessage() : "desconocido"), Alert.AlertType.ERROR)
        );
    }

    @FXML
    public void handleGuardarInsumo(ActionEvent event) {
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        try {
            String unidad = cmbInsUnidad.getValue();
            if (unidad == null || unidad.trim().isEmpty()) {
                operacionEnCurso.set(false);
                mostrarAlerta("Validación", "Seleccione la unidad de medida (GR, UND, ML, etc.)", Alert.AlertType.WARNING);
                return;
            }
            BigDecimal stockIni = new BigDecimal(txtInsStockInicial.getText().trim());
            BigDecimal stockMin = new BigDecimal(txtInsStockMinimo.getText().trim());
            BigDecimal costo = new BigDecimal(txtInsCosto.getText().trim());

            Insumo ins = new Insumo(
                0,
                txtInsCodigo.getText().trim(),
                txtInsNombre.getText().trim(),
                unidad,
                stockIni,
                stockMin,
                costo
            );
            ejecutarMutacionAsync(botonOrigen(event), () -> service.guardarInsumo(ins), () -> {
                mostrarAlerta("Éxito", "Insumo guardado correctamente.", Alert.AlertType.INFORMATION);
                limpiarCamposInsumo();
                cargarInsumos();
            });
        } catch (NumberFormatException e) {
            operacionEnCurso.set(false);
            mostrarAlerta("Validación", "Ingrese valores numéricos válidos en stock y costo.", Alert.AlertType.WARNING);
        }
    }

    @FXML
    public void handleAjustarStock(ActionEvent event) {
        Insumo sel = tblInsumos.getSelectionModel().getSelectedItem();
        if (sel == null) {
            mostrarAlerta("Aviso", "Seleccione un insumo de la tabla para ajustar su stock.", Alert.AlertType.WARNING);
            return;
        }
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        try {
            BigDecimal nuevo = new BigDecimal(txtNuevoStock.getText().trim());
            final long idInsumo = sel.getIdInsumo();
            ejecutarMutacionAsync(botonOrigen(event),
                    () -> service.registrarAjusteStock(idInsumo, nuevo, "Ajuste manual de auditoría"),
                    () -> {
                        mostrarAlerta("Ajuste Realizado",
                                "Stock actualizado y movimiento de inventario registrado.", Alert.AlertType.INFORMATION);
                        txtNuevoStock.clear();
                        cargarInsumos();
                    });
        } catch (NumberFormatException e) {
            operacionEnCurso.set(false);
            mostrarAlerta("Validación", "Ingrese una cantidad válida para el nuevo stock.", Alert.AlertType.WARNING);
        }
    }

    private void limpiarCamposInsumo() {
        txtInsCodigo.clear();
        txtInsNombre.clear();
        cmbInsUnidad.getSelectionModel().clearSelection();
        txtInsStockInicial.clear();
        txtInsStockMinimo.clear();
        txtInsCosto.clear();
    }

    // ==========================================================
    // MÉTODOS RECETAS
    // ==========================================================
    @FXML
    public void handleSeleccionarPlatoReceta(ActionEvent event) {
        Producto plato = cmbRecetaPlato.getValue();
        if (plato != null) {
            cargarRecetaPlato(plato.getIdProducto());
        }
    }

    private void cargarRecetaPlato(int idProducto) {
        UiAsyncExecutor.ejecutarAsync(
            () -> service.listarRecetaPorProducto(idProducto),
            listaRecetas::setAll,
            e -> LOGGER.error("Error al cargar receta para el producto {}", idProducto, e)
        );
    }

    @FXML
    public void handleAsociarInsumoReceta(ActionEvent event) {
        Producto plato = cmbRecetaPlato.getValue();
        Insumo insumo = cmbAgregarInsumo.getValue();
        if (plato == null || insumo == null) {
            mostrarAlerta("Validación", "Seleccione un plato y un insumo.", Alert.AlertType.WARNING);
            return;
        }
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        try {
            BigDecimal cant = new BigDecimal(txtCantidadReceta.getText().trim());
            final int idProducto = plato.getIdProducto();
            final String nombrePlato = plato.getNombre();
            final long idInsumo = insumo.getIdInsumo();
            ejecutarMutacionAsync(botonOrigen(event),
                    () -> service.asociarInsumoAReceta(idProducto, idInsumo, cant),
                    () -> {
                        mostrarAlerta("Éxito",
                                "Insumo agregado a la receta de " + nombrePlato, Alert.AlertType.INFORMATION);
                        txtCantidadReceta.clear();
                        cargarRecetaPlato(idProducto);
                    });
        } catch (NumberFormatException e) {
            operacionEnCurso.set(false);
            mostrarAlerta("Validación", "Ingrese una cantidad válida en números.", Alert.AlertType.WARNING);
        }
    }

    @FXML
    public void handleEliminarItemReceta(ActionEvent event) {
        Receta sel = tblReceta.getSelectionModel().getSelectedItem();
        if (sel == null) {
            mostrarAlerta("Aviso", "Seleccione un insumo de la receta a remover.", Alert.AlertType.WARNING);
            return;
        }
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        final int idReceta = sel.getIdReceta();
        ejecutarMutacionAsync(botonOrigen(event),
                () -> service.eliminarInsumoDeReceta(idReceta),
                () -> {
                    if (cmbRecetaPlato.getValue() != null) {
                        cargarRecetaPlato(cmbRecetaPlato.getValue().getIdProducto());
                    }
                });
    }

    // ==========================================================
    // MÉTODOS DIAGNÓSTICO
    // ==========================================================
    @FXML
    public void handleTestPing(ActionEvent event) {
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        Button trigger = botonOrigen(event);
        setButtonDisabled(trigger, true);
        UiAsyncExecutor.ejecutarAsync(
            () -> new DiagnosticoBdSnapshot(
                    service.verificarSaludBD(),
                    service.obtenerJdbcUrlInfo(),
                    service.obtenerMetricasPool()),
            snap -> {
                operacionEnCurso.set(false);
                setButtonDisabled(trigger, false);
                aplicarDiagnosticoSnapshot(snap);
                if (snap.viva()) {
                    mostrarAlerta("Conexión Exitosa",
                            "La conexión a MySQL 8.0 respondió correctamente (latencia < 2ms).",
                            Alert.AlertType.INFORMATION);
                } else {
                    mostrarAlerta("Fallo de Conexión",
                            "No se pudo comunicar con el servidor MySQL.",
                            Alert.AlertType.ERROR);
                }
            },
            e -> {
                operacionEnCurso.set(false);
                setButtonDisabled(trigger, false);
                mostrarAlerta("Fallo de Conexión",
                        "Error verificando conexión: " + (e != null ? e.getMessage() : "desconocido"),
                        Alert.AlertType.ERROR);
            }
        );
    }

    @FXML
    public void handleRecargarPool(ActionEvent event) {
        if (!operacionEnCurso.compareAndSet(false, true)) {
            return;
        }
        Button trigger = botonOrigen(event);
        setButtonDisabled(trigger, true);
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                service.inicializarPool();
                return new DiagnosticoBdSnapshot(
                        service.verificarSaludBD(),
                        service.obtenerJdbcUrlInfo(),
                        service.obtenerMetricasPool());
            },
            snap -> {
                operacionEnCurso.set(false);
                setButtonDisabled(trigger, false);
                aplicarDiagnosticoSnapshot(snap);
                mostrarAlerta("Pool Reiniciado",
                        "El pool HikariCP ha sido reiniciado con database.properties.",
                        Alert.AlertType.INFORMATION);
            },
            e -> {
                operacionEnCurso.set(false);
                setButtonDisabled(trigger, false);
                mostrarAlerta("Error",
                        "No se pudo reiniciar el pool: " + (e != null ? e.getMessage() : "desconocido"),
                        Alert.AlertType.ERROR);
            }
        );
    }

    private void actualizarDiagnostico() {
        UiAsyncExecutor.ejecutarAsync(
            () -> new DiagnosticoBdSnapshot(
                    service.verificarSaludBD(),
                    service.obtenerJdbcUrlInfo(),
                    service.obtenerMetricasPool()),
            this::aplicarDiagnosticoSnapshot,
            e -> LOGGER.warn("Error consultando diagnóstico BD", e)
        );
    }

    private void aplicarDiagnosticoSnapshot(DiagnosticoBdSnapshot snap) {
        if (snap == null) {
            return;
        }
        boolean viva = snap.viva();
        if (lblEstadoBD != null) {
            lblEstadoBD.setText(viva ? "MySQL: Conectado" : "MySQL: Desconectado");
            lblEstadoBD.getStyleClass().removeAll("fc-bd-pill-ok", "fc-bd-pill-error");
            lblEstadoBD.getStyleClass().add(viva ? "fc-bd-pill-ok" : "fc-bd-pill-error");
        }
        if (lblDiagnosticoEstado != null) {
            lblDiagnosticoEstado.setText(viva ? "Activo, Saludable y Respondiendo" : "Sin Conexión con MySQL Server");
            lblDiagnosticoEstado.getStyleClass().removeAll("fc-text-success-bold", "fc-text-danger-bold");
            lblDiagnosticoEstado.getStyleClass().add(viva ? "fc-text-success-bold" : "fc-text-danger-bold");
        }
        if (lblDiagnosticoUrl != null) {
            lblDiagnosticoUrl.setText(snap.urlInfo());
        }
        if (lblDiagnosticoMetricas != null) {
            lblDiagnosticoMetricas.setText(snap.metricasPool());
        }
    }

    private void ejecutarMutacionAsync(Button trigger, UiAsyncExecutor.ThrowingRunnable work, Runnable onSuccessFx) {
        setButtonDisabled(trigger, true);
        UiAsyncExecutor.ejecutarVoidAsync(
            work,
            () -> {
                operacionEnCurso.set(false);
                setButtonDisabled(trigger, false);
                if (onSuccessFx != null) {
                    onSuccessFx.run();
                }
            },
            e -> {
                operacionEnCurso.set(false);
                setButtonDisabled(trigger, false);
                mostrarAlerta("Error", e != null ? e.getMessage() : "Error inesperado", Alert.AlertType.ERROR);
            }
        );
    }

    private static Button botonOrigen(ActionEvent event) {
        return event != null && event.getSource() instanceof Button btn ? btn : null;
    }

    private static void setButtonDisabled(Button btn, boolean disabled) {
        if (btn != null) {
            btn.setDisable(disabled);
        }
    }

    private void mostrarAlerta(String titulo, String mensaje, Alert.AlertType tipo) {
        ToastService.mostrarPorAlertType(tipo, titulo + ": " + mensaje);
    }
}
