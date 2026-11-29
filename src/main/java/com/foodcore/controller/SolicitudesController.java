package com.foodcore.controller;


import com.foodcore.config.AppContainer;
import com.foodcore.model.SolicitudAusencia;
import com.foodcore.model.Usuario;
import com.foodcore.security.ActorContext;
import com.foodcore.service.AusenciasVacacionesService;
import com.foodcore.service.AuthService;
import com.foodcore.service.SolicitudAusenciaConsultaService;
import com.foodcore.util.AnimationUtils;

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
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;


import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.OptionalInt;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador de Gestión de Ausencias, Vacaciones y Permisos (FoodCore v4.4.0).
 */
public class SolicitudesController {

    private static final Logger LOGGER = Logger.getLogger(SolicitudesController.class.getName());
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd/MM/yy");

    @FXML private StackPane rootSolicitudesStack;
    @FXML private ComboBox<String> cbTipoAusencia;
    @FXML private DatePicker dpFechaInicio;
    @FXML private DatePicker dpFechaFin;
    @FXML private TextField txtMotivo;
    @FXML private Button btnEnviarSolicitud;
    @FXML private Button btnActualizar;

    @FXML private Label lblCountPendientes;
    @FXML private Label lblCountAprobadas;
    @FXML private Label lblCountRechazadas;
    @FXML private Label lblEstadoTabla;

    @FXML private TableView<SolicitudAusencia> tblSolicitudes;
    @FXML private TableColumn<SolicitudAusencia, String> colEmpleado;
    @FXML private TableColumn<SolicitudAusencia, String> colTipo;
    @FXML private TableColumn<SolicitudAusencia, String> colRango;
    @FXML private TableColumn<SolicitudAusencia, String> colDias;
    @FXML private TableColumn<SolicitudAusencia, String> colMotivo;
    @FXML private TableColumn<SolicitudAusencia, String> colEstado;
    @FXML private TableColumn<SolicitudAusencia, Void> colAcciones;

    private final SolicitudAusenciaConsultaService solicitudConsultaService;
    private final AusenciasVacacionesService ausenciasService;
    private final ObservableList<SolicitudAusencia> listaSolicitudes = FXCollections.observableArrayList();

    public SolicitudesController() {
        this(AppContainer.getDefault().resolve(SolicitudAusenciaConsultaService.class),
                AppContainer.getDefault().ausenciasVacacionesService());
    }

    public SolicitudesController(SolicitudAusenciaConsultaService solicitudConsultaService,
                                 AusenciasVacacionesService ausenciasService) {
        this.solicitudConsultaService =
                java.util.Objects.requireNonNull(solicitudConsultaService, "solicitudConsultaService");
        this.ausenciasService = java.util.Objects.requireNonNull(ausenciasService, "ausenciasService");
    }

    @FXML
    public void initialize() {
        AnimationUtils.attachTactileFeedback(btnEnviarSolicitud);
        AnimationUtils.attachTactileFeedback(btnActualizar);

        if (cbTipoAusencia != null) {
            cbTipoAusencia.setItems(FXCollections.observableArrayList(
                "VACACIONES", "PERMISO_MEDICO", "ASUNTO_PERSONAL", "LICENCIA"
            ));
            cbTipoAusencia.setValue("VACACIONES");
        }
        if (dpFechaInicio != null) {
            dpFechaInicio.setValue(LocalDate.now().plusDays(1));
        }
        if (dpFechaFin != null) {
            dpFechaFin.setValue(LocalDate.now().plusDays(3));
        }

        configurarTabla();
        cargarSolicitudesAsync();
    }

    private boolean usuarioEsGerente() {
        Usuario u = AuthService.getUsuarioSesionActual();
        if (u == null || u.getNombreRol() == null) {
            return true; // Default en tests sin login previo
        }
        String r = u.getNombreRol().toUpperCase();
        return r.contains("ADMIN") || r.contains("GERENTE") || r.contains("SUPERVISOR");
    }

    private void configurarTabla() {
        colEmpleado.setCellValueFactory(c -> new SimpleStringProperty(
            c.getValue().getNombreUsuario() != null ? c.getValue().getNombreUsuario() : "Colaborador #" + c.getValue().getIdUsuario()
        ));
        colTipo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getTipo()));
        colRango.setCellValueFactory(c -> {
            String ini = c.getValue().getFechaInicio() != null ? c.getValue().getFechaInicio().format(FMT) : "-";
            String fin = c.getValue().getFechaFin() != null ? c.getValue().getFechaFin().format(FMT) : "-";
            return new SimpleStringProperty(ini + " al " + fin);
        });
        if (colDias != null) {
            colDias.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getDiasSolicitados() + " d"));
        }
        colMotivo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getMotivo()));
        colEstado.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getEstado()));

        colEstado.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String estado, boolean empty) {
                super.updateItem(estado, empty);
                if (empty || estado == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    Label pill = new Label(estado);
                    if ("APROBADA".equalsIgnoreCase(estado)) {
                        pill.getStyleClass().add("badge-pill-success");
                    } else if ("RECHAZADA".equalsIgnoreCase(estado)) {
                        pill.getStyleClass().add("badge-pill-danger");
                    } else {
                        pill.getStyleClass().add("badge-pill-warning");
                    }
                    setGraphic(pill);
                    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                }
            }
        });

        colAcciones.setCellFactory(col -> new TableCell<>() {
            private final Button btnAprobar = new Button("Aprobar");
            private final Button btnRechazar = new Button("Rechazar");
            private final HBox box = new HBox(6.0, btnAprobar, btnRechazar);

            {
                box.setAlignment(Pos.CENTER);
                btnAprobar.getStyleClass().add("fc-btn-approve-xs");
                btnRechazar.getStyleClass().add("fc-btn-reject-xs");
                AnimationUtils.attachTactileFeedback(btnAprobar);
                AnimationUtils.attachTactileFeedback(btnRechazar);
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    SolicitudAusencia sol = getTableRow().getItem();
                    boolean pendiente = "PENDIENTE".equalsIgnoreCase(sol.getEstado());
                    boolean puedeGestionar = usuarioEsGerente() && pendiente;
                    btnAprobar.setDisable(!puedeGestionar);
                    btnRechazar.setDisable(!puedeGestionar);
                    if (!pendiente) {
                        Label lblResuelto = new Label("✓ Procesado");
                        lblResuelto.getStyleClass().add("text-caption-muted");
                        setGraphic(lblResuelto);
                    } else if (!usuarioEsGerente()) {
                        Label lblEsp = new Label("En revisión");
                        lblEsp.getStyleClass().add("text-caption-muted");
                        setGraphic(lblEsp);
                    } else {
                        btnAprobar.setOnAction(ev -> ejecutarCambioEstadoSolicitudAsync(
                                sol, "APROBADA", "Aprobado por Gerencia"));
                        btnRechazar.setOnAction(ev -> ejecutarCambioEstadoSolicitudAsync(
                                sol, "RECHAZADA", "Rechazado por cobertura de turno"));
                        setGraphic(box);
                    }
                }
            }
        });

        tblSolicitudes.setItems(listaSolicitudes);
    }

    public void cargarSolicitudesAsync() {
        final boolean esGerente = usuarioEsGerente();
        final OptionalInt optId = ActorContext.currentSessionUserId();
        if (!esGerente && optId.isEmpty()) {
            listaSolicitudes.clear();
            actualizarContadores();
            return;
        }
        final int idUsr = optId.orElse(0);
        UiAsyncExecutor.ejecutarAsync(
            () -> solicitudConsultaService.listarSolicitudes(esGerente, idUsr),
            data -> {
                listaSolicitudes.setAll(data);
                actualizarContadores();
            },
            e -> LOGGER.log(Level.WARNING, "Aviso al cargar solicitudes de ausencia", e)
        );
    }

    public void cargarSolicitudesSincrono() {
        try {
            boolean esGerente = usuarioEsGerente();
            OptionalInt optId = ActorContext.currentSessionUserId();
            if (!esGerente && optId.isEmpty()) {
                listaSolicitudes.clear();
                actualizarContadores();
                return;
            }
            int idUsr = optId.orElse(0);
            List<SolicitudAusencia> data = solicitudConsultaService.listarSolicitudes(esGerente, idUsr);
            listaSolicitudes.setAll(data);
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Aviso al cargar solicitudes de ausencia", e);
        }
        actualizarContadores();
    }

    private void actualizarContadores() {
        int pend = 0;
        int aprob = 0;
        int rech = 0;
        for (SolicitudAusencia s : listaSolicitudes) {
            if ("APROBADA".equalsIgnoreCase(s.getEstado())) {
                aprob++;
            } else if ("RECHAZADA".equalsIgnoreCase(s.getEstado())) {
                rech++;
            } else {
                pend++;
            }
        }
        if (lblCountPendientes != null) {
            lblCountPendientes.setText(String.valueOf(pend));
        }
        if (lblCountAprobadas != null) {
            lblCountAprobadas.setText(String.valueOf(aprob));
        }
        if (lblCountRechazadas != null) {
            lblCountRechazadas.setText(String.valueOf(rech));
        }
        if (lblEstadoTabla != null) {
            lblEstadoTabla.setText(listaSolicitudes.size() + " registros");
        }
    }

    @FXML
    public void handleRefrescar(ActionEvent event) {
        cargarSolicitudesAsync();
    }

    @FXML
    public void handleEnviarSolicitud(ActionEvent event) {
        String tipo = cbTipoAusencia.getValue() != null ? cbTipoAusencia.getValue() : "VACACIONES";
        LocalDate ini = dpFechaInicio.getValue();
        LocalDate fin = dpFechaFin.getValue();
        String motivo = txtMotivo.getText() != null ? txtMotivo.getText().trim() : "";

        if (ini == null || fin == null || fin.isBefore(ini)) {
            mostrarToast("La fecha de fin debe ser posterior o igual a la fecha de inicio.", true);
            return;
        }
        if (motivo.isEmpty()) {
            mostrarToast("Ingrese un motivo para su solicitud.", true);
            return;
        }

        int idUsr = ActorContext.requireSessionUserId("registrarSolicitudAusencia");

        btnEnviarSolicitud.setDisable(true);
        UiAsyncExecutor.ejecutarAsync(
            () -> ausenciasService.registrarSolicitud(idUsr, tipo, ini, fin, motivo),
            sol -> {
                btnEnviarSolicitud.setDisable(false);
                txtMotivo.clear();
                mostrarToast("Solicitud enviada correctamente para revisión gerencial.", false);
                cargarSolicitudesAsync();
            },
            e -> {
                btnEnviarSolicitud.setDisable(false);
                mostrarToast("Error al registrar solicitud: " + (e != null ? e.getMessage() : "desconocido"), true);
            }
        );
    }

    private void ejecutarCambioEstadoSolicitudAsync(SolicitudAusencia sol, String estado, String comentario) {
        if (sol == null) {
            return;
        }
        Usuario aprobador = AuthService.getUsuarioSesionActual();
        Integer idAprobador = aprobador != null && aprobador.getIdUsuario() > 0 ? aprobador.getIdUsuario() : null;
        UiAsyncExecutor.ejecutarVoidAsync(
            () -> {
                if ("APROBADA".equalsIgnoreCase(estado)) {
                    ausenciasService.aprobarSolicitud(sol.getIdSolicitud(), comentario, idAprobador);
                } else {
                    ausenciasService.rechazarSolicitud(sol.getIdSolicitud(), comentario, idAprobador);
                }
            },
            () -> {
                sol.setEstado(estado);
                tblSolicitudes.refresh();
                actualizarContadores();
                mostrarToast("Solicitud #" + sol.getIdSolicitud() + " " + estado + ".", false);
            },
            e -> mostrarToast("Error al actualizar solicitud: " + (e != null ? e.getMessage() : "desconocido"), true)
        );
    }

    public SolicitudAusencia registrarSolicitud(int idUsuario, String tipo, LocalDate inicio, LocalDate fin, String motivo) throws Exception {
        SolicitudAusencia sol = ausenciasService.registrarSolicitud(idUsuario, tipo, inicio, fin, motivo);
        cargarSolicitudesSincrono();
        return sol;
    }

    public void aprobarSolicitud(SolicitudAusencia sol) {
        if (sol == null) {
            return;
        }
        try {
            Usuario aprobador = AuthService.getUsuarioSesionActual();
            Integer idAprobador = aprobador != null && aprobador.getIdUsuario() > 0 ? aprobador.getIdUsuario() : null;
            ausenciasService.aprobarSolicitud(sol.getIdSolicitud(), "Aprobado por Gerencia", idAprobador);
            sol.setEstado("APROBADA");
            tblSolicitudes.refresh();
            actualizarContadores();
            mostrarToast("Solicitud #" + sol.getIdSolicitud() + " APROBADA.", false);
        } catch (Exception e) {
            mostrarToast("Error al aprobar solicitud: " + e.getMessage(), true);
        }
    }

    public void rechazarSolicitud(SolicitudAusencia sol) {
        if (sol == null) {
            return;
        }
        try {
            Usuario aprobador = AuthService.getUsuarioSesionActual();
            Integer idAprobador = aprobador != null && aprobador.getIdUsuario() > 0 ? aprobador.getIdUsuario() : null;
            ausenciasService.rechazarSolicitud(sol.getIdSolicitud(), "Rechazado por cobertura de turno", idAprobador);
            sol.setEstado("RECHAZADA");
            tblSolicitudes.refresh();
            actualizarContadores();
            mostrarToast("Solicitud #" + sol.getIdSolicitud() + " RECHAZADA.", false);
        } catch (Exception e) {
            mostrarToast("Error al rechazar solicitud: " + e.getMessage(), true);
        }
    }

    private void mostrarToast(String msg, boolean error) {
        if (rootSolicitudesStack != null && rootSolicitudesStack.getScene() != null) {
            AnimationUtils.mostrarToast(rootSolicitudesStack, msg, error);
        }
    }

    public ObservableList<SolicitudAusencia> getListaSolicitudes() {
        return listaSolicitudes;
    }
}
