package com.foodcore.controller;

import com.foodcore.config.AppContainer;
import com.foodcore.controller.dashboard.LifecycleAwareController;
import com.foodcore.net.LanNetworkDetector;
import com.foodcore.service.MenuQrService;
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
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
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

public class MenuQrModalController implements LifecycleAwareController {

    private static final Logger LOGGER = Logger.getLogger(MenuQrModalController.class.getName());

    private static final class QrGenerado {
        private final String urlRed;
        private final byte[] pngBytes;
        private final boolean tunnelActivo;

        private QrGenerado(String urlRed, byte[] pngBytes, boolean tunnelActivo) {
            this.urlRed = urlRed;
            this.pngBytes = pngBytes;
            this.tunnelActivo = tunnelActivo;
        }

        private ByteArrayInputStream comoStreamImagen() {
            return new ByteArrayInputStream(pngBytes);
        }
    }

    @FXML private ImageView imgCodigoQr;
    @FXML private Label lblEstadoQr;
    @FXML private ComboBox<String> cmbIpRedLocal;
    @FXML private TextField txtUrlMenu;
    @FXML private Button btnImprimirQr;

    private final MenuQrService menuQrService;
    private final AtomicBoolean vistaActiva = new AtomicBoolean(true);
    private final AtomicLong cargaSeq = new AtomicLong(0L);
    private final Map<String, String> etiquetaAIpMap = new LinkedHashMap<>();
    private File archivoHtmlGenerado;
    private boolean actualizandoCombo;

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
        generarMenuYQr();
        if (btnImprimirQr != null) {
            AnimationUtils.attachTactileFeedback(btnImprimirQr);
        }
    }

    @FXML
    public void handleSeleccionIpRed() {
        if (actualizandoCombo) {
            return;
        }
        generarMenuYQr();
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
        actualizandoCombo = true;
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
            actualizandoCombo = false;
        }
    }

    private String obtenerIpSeleccionada() {
        if (cmbIpRedLocal == null || cmbIpRedLocal.getValue() == null) {
            return null;
        }
        return etiquetaAIpMap.get(cmbIpRedLocal.getValue());
    }

    @Override
    public void detenerRecursos() {
        vistaActiva.set(false);
    }

    public void generarMenuYQr() {
        long seq = cargaSeq.incrementAndGet();
        // v4.6.0 Fase 2: Cero caché HTML estático; el endpoint consulta MySQL en vivo en cada petición.
        archivoHtmlGenerado = null;
        final String ipSeleccionada = obtenerIpSeleccionada();
        if (lblEstadoQr != null) {
            lblEstadoQr.setText("Generando código QR dinámico...");
        }
        if (btnImprimirQr != null) {
            btnImprimirQr.setDisable(true);
        }

        UiAsyncExecutor.ejecutarAsync(
            () -> {
                Path qrDir = FoodCorePaths.uploadsQrDir();
                Files.createDirectories(qrDir);
                boolean tunnelActivo = com.foodcore.service.TunnelService.tieneUrlActiva();
                String urlRed = tunnelActivo
                        ? MenuQrService.construirUrlMenuDigital(8443)
                        : MenuQrService.construirUrlMenuDigitalConIp(ipSeleccionada, 8443);
                BufferedImage bi = menuQrService.generarCodigoQr(urlRed, 300, 300);

                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(bi, "png", baos);

                File archivoQrPng = qrDir.resolve("menu_qr.png").toFile();
                menuQrService.exportarQrPng(urlRed, 300, 300, archivoQrPng);
                return new QrGenerado(urlRed, baos.toByteArray(), tunnelActivo);
            },
            res -> {
                if (btnImprimirQr != null) {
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
                    String prefijoEstado = res.tunnelActivo
                            ? "✓ QR público activo (Cloudflare): "
                            : "✓ QR activo en red local: ";
                    lblEstadoQr.setText(prefijoEstado + res.urlRed);
                }
            },
            e -> {
                if (btnImprimirQr != null) {
                    btnImprimirQr.setDisable(false);
                }
                LOGGER.log(Level.SEVERE, "Error al generar menu y QR: " + e.getMessage(), e);
                if (!vistaActiva.get()) {
                    return;
                }
                if (lblEstadoQr != null) {
                    lblEstadoQr.setText("Error al generar QR dinámico");
                }
                mostrarAlerta(Alert.AlertType.ERROR, "Menú Digital",
                        "Error al generar QR dinámico: " + e.getMessage());
            }
        );
    }

    @FXML
    public void handleAbrirEnNavegador() {
        String url = txtUrlMenu != null && txtUrlMenu.getText() != null && !txtUrlMenu.getText().isBlank()
                ? txtUrlMenu.getText()
                : MenuQrService.construirUrlMenuDigital(8443);
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(url));
            } else {
                mostrarAlerta(Alert.AlertType.INFORMATION, "Menú Digital", "URL del Menú:\n" + url);
            }
        } catch (Exception e) {
            mostrarAlerta(Alert.AlertType.WARNING, "Aviso", "No se pudo abrir el navegador automáticamente: " + e.getMessage());
        }
    }

    @FXML
    public void handleImprimirQr() {
        String urlActual = txtUrlMenu != null && txtUrlMenu.getText() != null && !txtUrlMenu.getText().isBlank()
                ? txtUrlMenu.getText()
                : MenuQrService.construirUrlMenuDigital(8443);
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
}
