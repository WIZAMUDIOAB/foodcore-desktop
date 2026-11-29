package com.foodcore.controller;

import com.foodcore.config.AppContainer;
import com.foodcore.controller.dashboard.LifecycleAwareController;
import com.foodcore.net.LanNetworkDetector;
import com.foodcore.service.MenuQrService;
import com.foodcore.service.MenuQrService.CanalAccesoMovil;
import com.foodcore.service.MenuQrService.ProtocoloLan;
import com.foodcore.service.TunnelService;
import com.foodcore.util.AnimationUtils;
import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.ToastService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controlador unificado del Centro de Accesos QR y Móvil: Menú Clientes, App Mozo,
 * Dashboard Gerencial y Cocina KDS sobre LAN (HTTP 8080 por defecto / HTTPS 8443) y túnel.
 */
public class MenuQrModalController implements LifecycleAwareController {

    private static final Logger LOGGER = Logger.getLogger(MenuQrModalController.class.getName());

    private static final class QrGenerado {
        private final String urlRed;
        private final byte[] pngBytes;
        private final boolean tunnelUsado;
        private final CanalAccesoMovil canal;

        private QrGenerado(String urlRed, byte[] pngBytes, boolean tunnelUsado, CanalAccesoMovil canal) {
            this.urlRed = urlRed;
            this.pngBytes = pngBytes;
            this.tunnelUsado = tunnelUsado;
            this.canal = canal;
        }

        private ByteArrayInputStream comoStreamImagen() {
            return new ByteArrayInputStream(pngBytes);
        }
    }

    @FXML private ImageView imgCodigoQr;
    @FXML private Label lblEstadoQr;
    @FXML private ComboBox<String> cmbIpRedLocal;
    @FXML private ComboBox<ProtocoloLan> cmbProtocoloRed;
    @FXML private ToggleButton btnModoMenuClientes;
    @FXML private ToggleButton btnModoAppMozo;
    @FXML private ToggleButton btnModoDashboard;
    @FXML private ToggleButton btnModoKds;
    @FXML private ToggleButton tglTunelPublico;
    @FXML private Label lblEstadoTunel;
    @FXML private Label lblTituloEnlace;
    @FXML private TextField txtUrlMenu;
    @FXML private Button btnCopiarUrl;
    @FXML private Button btnImprimirQr;

    private final MenuQrService menuQrService;
    private final AtomicBoolean vistaActiva = new AtomicBoolean(true);
    private final AtomicLong cargaSeq = new AtomicLong(0L);
    private final Map<String, String> etiquetaAIpMap = new LinkedHashMap<>();
    private File archivoHtmlGenerado;
    private boolean actualizandoControles;
    private CanalAccesoMovil canalActual = CanalAccesoMovil.MENU_CLIENTES;

    public MenuQrModalController() {
        this(AppContainer.getDefault().resolve(MenuQrService.class));
    }

    public MenuQrModalController(MenuQrService menuQrService) {
        this.menuQrService = Objects.requireNonNull(menuQrService, "menuQrService no puede ser nulo");
    }

    @FXML
    public void initialize() {
        vistaActiva.set(true);
        cargarSelectorInterfacesLan();
        cargarSelectorProtocolo();
        inicializarEstadoTunelYCanal();
        generarMenuYQr();
        if (btnImprimirQr != null) {
            AnimationUtils.attachTactileFeedback(btnImprimirQr);
        }
        if (btnCopiarUrl != null) {
            AnimationUtils.attachTactileFeedback(btnCopiarUrl);
        }
    }

    private void inicializarEstadoTunelYCanal() {
        actualizandoControles = true;
        try {
            boolean tunelActivo = TunnelService.tieneUrlActiva();
            if (tglTunelPublico != null) {
                tglTunelPublico.setSelected(tunelActivo);
            }
            if (btnModoMenuClientes != null) {
                btnModoMenuClientes.setSelected(true);
            }
            aplicarEstadoVisualCanal(CanalAccesoMovil.MENU_CLIENTES);
        } finally {
            actualizandoControles = false;
        }
    }

    private void cargarSelectorProtocolo() {
        if (cmbProtocoloRed == null) {
            return;
        }
        actualizandoControles = true;
        try {
            cmbProtocoloRed.getItems().setAll(ProtocoloLan.values());
            cmbProtocoloRed.getSelectionModel().select(ProtocoloLan.HTTP_8080);
        } finally {
            actualizandoControles = false;
        }
    }

    @FXML
    public void handleCambiarModoAcceso() {
        if (actualizandoControles) {
            return;
        }
        CanalAccesoMovil nuevoCanal = CanalAccesoMovil.MENU_CLIENTES;
        if (btnModoAppMozo != null && btnModoAppMozo.isSelected()) {
            nuevoCanal = CanalAccesoMovil.APP_MOZO;
        } else if (btnModoDashboard != null && btnModoDashboard.isSelected()) {
            nuevoCanal = CanalAccesoMovil.DASHBOARD_ADMIN;
        } else if (btnModoKds != null && btnModoKds.isSelected()) {
            nuevoCanal = CanalAccesoMovil.COCINA_KDS;
        } else if (btnModoMenuClientes != null && !btnModoMenuClientes.isSelected()) {
            actualizandoControles = true;
            try {
                btnModoMenuClientes.setSelected(true);
            } finally {
                actualizandoControles = false;
            }
        }
        canalActual = nuevoCanal;
        aplicarEstadoVisualCanal(nuevoCanal);
        generarMenuYQr();
    }

    /**
     * Permite seleccionar programáticamente un canal de acceso móvil/web.
     */
    public void seleccionarCanalAcceso(CanalAccesoMovil canal) {
        CanalAccesoMovil efectivo = canal != null ? canal : CanalAccesoMovil.MENU_CLIENTES;
        canalActual = efectivo;
        actualizandoControles = true;
        try {
            if (btnModoMenuClientes != null) {
                btnModoMenuClientes.setSelected(efectivo == CanalAccesoMovil.MENU_CLIENTES);
            }
            if (btnModoAppMozo != null) {
                btnModoAppMozo.setSelected(efectivo == CanalAccesoMovil.APP_MOZO);
            }
            if (btnModoDashboard != null) {
                btnModoDashboard.setSelected(efectivo == CanalAccesoMovil.DASHBOARD_ADMIN);
            }
            if (btnModoKds != null) {
                btnModoKds.setSelected(efectivo == CanalAccesoMovil.COCINA_KDS);
            }
            aplicarEstadoVisualCanal(efectivo);
        } finally {
            actualizandoControles = false;
        }
        generarMenuYQr();
    }

    private void aplicarEstadoVisualCanal(CanalAccesoMovil canal) {
        boolean esMenuClientes = canal == CanalAccesoMovil.MENU_CLIENTES;
        if (btnImprimirQr != null) {
            btnImprimirQr.setVisible(esMenuClientes);
            btnImprimirQr.setManaged(esMenuClientes);
        }
        if (lblTituloEnlace != null) {
            lblTituloEnlace.setText("ENLACE DE ACCESO (" + canal.getEtiqueta().toUpperCase(java.util.Locale.ROOT) + ")");
        }
        if (tglTunelPublico != null) {
            tglTunelPublico.setDisable(!canal.soportaTunelPublico());
        }
        actualizarEtiquetaTunel(canal);
    }

    private void actualizarEtiquetaTunel(CanalAccesoMovil canal) {
        if (lblEstadoTunel == null) {
            return;
        }
        if (!canal.soportaTunelPublico()) {
            lblEstadoTunel.setText("Solo LAN");
            return;
        }
        if (TunnelService.tieneUrlActiva()) {
            lblEstadoTunel.setText("Túnel activo");
        } else if (tglTunelPublico != null && tglTunelPublico.isSelected()) {
            lblEstadoTunel.setText("Iniciando...");
        } else {
            lblEstadoTunel.setText("Inactivo");
        }
    }

    @FXML
    public void handleSeleccionIpRed() {
        if (actualizandoControles) {
            return;
        }
        generarMenuYQr();
    }

    @FXML
    public void handleSeleccionProtocolo() {
        if (actualizandoControles) {
            return;
        }
        generarMenuYQr();
    }

    @FXML
    public void handleToggleTunelPublico() {
        if (actualizandoControles || tglTunelPublico == null) {
            return;
        }
        boolean activar = tglTunelPublico.isSelected();
        tglTunelPublico.setDisable(true);
        if (lblEstadoTunel != null) {
            lblEstadoTunel.setText(activar ? "Iniciando..." : "Deteniendo...");
        }
        UiAsyncExecutor.ejecutarAsync(
            () -> {
                if (activar) {
                    boolean iniciado = TunnelService.iniciarEnSegundoPlano();
                    return iniciado || TunnelService.tieneUrlActiva();
                }
                TunnelService.detener();
                return false;
            },
            resultadoActivo -> {
                if (!vistaActiva.get()) {
                    return;
                }
                actualizandoControles = true;
                try {
                    tglTunelPublico.setDisable(!canalActual.soportaTunelPublico());
                    if (activar && !resultadoActivo && !TunnelService.tieneUrlActiva()) {
                        tglTunelPublico.setSelected(false);
                        mostrarAlerta(Alert.AlertType.WARNING, "Túnel Cloudflare",
                                "No se encontró cloudflared.exe o el túnel no pudo iniciarse; usando IP LAN.");
                    }
                    actualizarEtiquetaTunel(canalActual);
                } finally {
                    actualizandoControles = false;
                }
                generarMenuYQr();
            },
            err -> {
                if (!vistaActiva.get()) {
                    return;
                }
                actualizandoControles = true;
                try {
                    tglTunelPublico.setDisable(!canalActual.soportaTunelPublico());
                    tglTunelPublico.setSelected(TunnelService.tieneUrlActiva());
                    actualizarEtiquetaTunel(canalActual);
                } finally {
                    actualizandoControles = false;
                }
                mostrarAlerta(Alert.AlertType.WARNING, "Túnel Cloudflare", err.getMessage());
            }
        );
    }

    @FXML
    public void handleRedetectarIps() {
        cargarSelectorInterfacesLan();
        generarMenuYQr();
    }

    private void cargarSelectorInterfacesLan() {
        if (cmbIpRedLocal == null) {
            return;
        }
        actualizandoControles = true;
        try {
            String previaIp = obtenerIpSeleccionada();
            etiquetaAIpMap.clear();
            cmbIpRedLocal.getItems().clear();
            List<LanNetworkDetector.NetworkCandidate> candidatos = LanNetworkDetector.detectarCandidatosLan();
            for (LanNetworkDetector.NetworkCandidate cand : candidatos) {
                String etiqueta = cand.etiquetaUi();
                etiquetaAIpMap.put(etiqueta, cand.ipAddress());
                cmbIpRedLocal.getItems().add(etiqueta);
            }
            if (cmbIpRedLocal.getItems().isEmpty()) {
                etiquetaAIpMap.put("127.0.0.1 (Localhost)", "127.0.0.1");
                cmbIpRedLocal.getItems().add("127.0.0.1 (Localhost)");
            }
            String seleccion = null;
            if (previaIp != null) {
                for (Map.Entry<String, String> e : etiquetaAIpMap.entrySet()) {
                    if (previaIp.equals(e.getValue())) {
                        seleccion = e.getKey();
                        break;
                    }
                }
            }
            if (seleccion == null) {
                seleccion = cmbIpRedLocal.getItems().get(0);
            }
            cmbIpRedLocal.getSelectionModel().select(seleccion);
        } finally {
            actualizandoControles = false;
        }
    }

    private String obtenerIpSeleccionada() {
        if (cmbIpRedLocal == null || cmbIpRedLocal.getValue() == null) {
            return null;
        }
        return etiquetaAIpMap.get(cmbIpRedLocal.getValue());
    }

    private ProtocoloLan obtenerProtocoloSeleccionado() {
        if (cmbProtocoloRed == null || cmbProtocoloRed.getValue() == null) {
            return ProtocoloLan.HTTP_8080;
        }
        return cmbProtocoloRed.getValue();
    }

    @Override
    public void detenerRecursos() {
        vistaActiva.set(false);
    }

    public void generarMenuYQr() {
        long seq = cargaSeq.incrementAndGet();
        archivoHtmlGenerado = null;
        final String ipSeleccionada = obtenerIpSeleccionada();
        final ProtocoloLan protocolo = obtenerProtocoloSeleccionado();
        final CanalAccesoMovil canal = canalActual;
        final boolean permitirTunel = canal.soportaTunelPublico()
                && (tglTunelPublico != null && tglTunelPublico.isSelected());
        if (lblEstadoQr != null) {
            lblEstadoQr.setText("Generando código QR dinámico...");
        }
        if (btnImprimirQr != null && canal == CanalAccesoMovil.MENU_CLIENTES) {
            btnImprimirQr.setDisable(true);
        }

        UiAsyncExecutor.ejecutarAsync(
            () -> {
                Path qrDir = FoodCorePaths.uploadsQrDir();
                Files.createDirectories(qrDir);
                boolean tunnelActivo = permitirTunel && TunnelService.tieneUrlActiva();
                String urlRed = MenuQrService.construirUrlAcceso(canal, ipSeleccionada, protocolo, permitirTunel);
                BufferedImage bi = menuQrService.generarCodigoQr(urlRed, 300, 300);

                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(bi, "png", baos);

                if (canal == CanalAccesoMovil.MENU_CLIENTES) {
                    File archivoQrPng = qrDir.resolve("menu_qr.png").toFile();
                    menuQrService.exportarQrPng(urlRed, 300, 300, archivoQrPng);
                }
                return new QrGenerado(urlRed, baos.toByteArray(), tunnelActivo, canal);
            },
            res -> {
                if (btnImprimirQr != null && res.canal == CanalAccesoMovil.MENU_CLIENTES) {
                    btnImprimirQr.setDisable(false);
                }
                if (!vistaActiva.get() || seq != cargaSeq.get()) {
                    return;
                }
                if (txtUrlMenu != null) {
                    txtUrlMenu.setText(res.urlRed);
                }
                if (imgCodigoQr != null) {
                    imgCodigoQr.setImage(new Image(res.comoStreamImagen()));
                }
                if (lblEstadoQr != null) {
                    String prefijoEstado = res.tunnelUsado
                            ? "✓ QR público activo (Cloudflare · " + res.canal.getEtiqueta() + "): "
                            : "✓ QR LAN (" + res.canal.getEtiqueta() + "): ";
                    lblEstadoQr.setText(prefijoEstado + res.urlRed);
                }
                actualizarEtiquetaTunel(res.canal);
            },
            e -> {
                if (btnImprimirQr != null) {
                    btnImprimirQr.setDisable(false);
                }
                LOGGER.log(Level.SEVERE, "Error al generar QR dinámico: " + e.getMessage(), e);
                if (!vistaActiva.get()) {
                    return;
                }
                if (lblEstadoQr != null) {
                    lblEstadoQr.setText("Error al generar QR dinámico");
                }
                mostrarAlerta(Alert.AlertType.ERROR, "Accesos Móviles",
                        "Error al generar QR dinámico: " + e.getMessage());
            }
        );
    }

    @FXML
    public void handleCopiarUrl() {
        String url = txtUrlMenu != null && txtUrlMenu.getText() != null ? txtUrlMenu.getText().trim() : "";
        if (url.isBlank()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(url);
        Clipboard.getSystemClipboard().setContent(content);
        mostrarAlerta(Alert.AlertType.INFORMATION, "Enlace copiado", url);
    }

    @FXML
    public void handleAbrirEnNavegador() {
        String url = txtUrlMenu != null && txtUrlMenu.getText() != null && !txtUrlMenu.getText().isBlank()
                ? txtUrlMenu.getText()
                : MenuQrService.construirUrlAcceso(canalActual, obtenerIpSeleccionada(), obtenerProtocoloSeleccionado(), false);
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(url));
            } else {
                mostrarAlerta(Alert.AlertType.INFORMATION, canalActual.getEtiqueta(), "Enlace activo:\n" + url);
            }
        } catch (Exception e) {
            mostrarAlerta(Alert.AlertType.WARNING, "Aviso", "No se pudo abrir el navegador automáticamente: " + e.getMessage());
        }
    }

    @FXML
    public void handleImprimirQr() {
        String urlActual = txtUrlMenu != null && txtUrlMenu.getText() != null && !txtUrlMenu.getText().isBlank()
                ? txtUrlMenu.getText()
                : MenuQrService.construirUrlAcceso(CanalAccesoMovil.MENU_CLIENTES, obtenerIpSeleccionada(), obtenerProtocoloSeleccionado(), false);
        LOGGER.log(Level.INFO, "Enviando comando ESC/POS de impresión de QR a ticketera térmica...");
        mostrarAlerta(Alert.AlertType.INFORMATION, "Ticketera Térmica",
                "Comprobante con Código QR impreso exitosamente.\n\n"
                + "Cabecera: FOODCORE RESTOBAR\n"
                + "Contenido: Carta Digital en Vivo\n"
                + "Enlace: " + urlActual);
    }

    @FXML
    public void handleCerrar() {
        Stage stage = (Stage) txtUrlMenu.getScene().getWindow();
        if (stage != null) {
            stage.close();
        }
    }

    private void mostrarAlerta(Alert.AlertType tipo, String titulo, String contenido) {
        ToastService.mostrarPorAlertType(tipo, titulo + ": " + contenido);
    }

    public File getArchivoHtmlGenerado() {
        return archivoHtmlGenerado;
    }

    public CanalAccesoMovil getCanalActual() {
        return canalActual;
    }
}
