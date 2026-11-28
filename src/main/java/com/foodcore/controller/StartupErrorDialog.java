package com.foodcore.controller;

import com.foodcore.util.DialogService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Diálogos gráficos JavaFX para errores irrecuperables de arranque y bloqueo de instancia única.
 */
public final class StartupErrorDialog {

    private static final Logger LOGGER = Logger.getLogger(StartupErrorDialog.class.getName());

    private StartupErrorDialog() {
    }

    /**
     * Muestra un diálogo claro informando que ya existe una instancia abierta de FoodCore ERP.
     */
    public static void showAlreadyRunningWarning(Path lockFile) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        String detalle = "Ya existe una instancia activa de FoodCore ERP en este equipo.\n\n"
                + "Revise la barra de tareas o cierre la ventana abierta antes de iniciar otra.\n"
                + (lockFile != null ? "Archivo de bloqueo: " + lockFile : "");
        runAlertSafely(Alert.AlertType.WARNING,
                "FoodCore ERP ya está en ejecución",
                "Instancia única activa",
                detalle,
                null);
    }

    /**
     * Muestra un diálogo gráfico detallado ante un error irrecuperable de arranque y registra el detalle en log.
     */
    public static void showFatalError(
            String title,
            String header,
            String message,
            Path logFile,
            Throwable cause) {
        LOGGER.log(Level.SEVERE, (header != null ? header + ": " : "") + message, cause);
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        StringBuilder fullMessage = new StringBuilder();
        if (message != null && !message.isBlank()) {
            fullMessage.append(message.trim());
        } else {
            fullMessage.append("Error inesperado durante el arranque de la aplicación.");
        }
        if (logFile != null) {
            fullMessage.append("\n\nRegistro detallado en:\n").append(logFile.toAbsolutePath());
        }
        runAlertSafely(Alert.AlertType.ERROR,
                title != null ? title : "Error al iniciar FoodCore ERP",
                header != null ? header : "No se pudo iniciar FoodCore ERP",
                fullMessage.toString(),
                cause);
    }

    private static void runAlertSafely(
            Alert.AlertType type,
            String title,
            String header,
            String content,
            Throwable cause) {
        Runnable showAction = () -> mostrarAlertEnFx(type, title, header, content, cause);
        if (Platform.isFxApplicationThread()) {
            showAction.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        try {
            UiAsyncExecutor.runOnFx(() -> {
                try {
                    showAction.run();
                } finally {
                    latch.countDown();
                }
            });
            latch.await();
        } catch (IllegalStateException notStarted) {
            try {
                Platform.startup(() -> {
                    try {
                        showAction.run();
                    } finally {
                        latch.countDown();
                        Platform.exit();
                    }
                });
                latch.await();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException ex) {
                LOGGER.log(Level.FINE, "No se pudo inicializar diálogo JavaFX de arranque", ex);
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private static void mostrarAlertEnFx(
            Alert.AlertType type,
            String title,
            String header,
            String content,
            Throwable cause) {
        Alert alert = DialogService.crearAlerta(type, title, header, content);

        if (cause != null) {
            StringBuilder details = new StringBuilder();
            Throwable current = cause;
            int depth = 0;
            while (current != null && depth < 5) {
                if (depth > 0) {
                    details.append("\nCausa: ");
                }
                String msg = current.getMessage() != null ? current.getMessage() : "Error interno";
                details.append(current.getClass().getSimpleName()).append(": ").append(msg);
                current = current.getCause();
                depth++;
            }
            details.append("\n\nRevise el detalle completo en %LOCALAPPDATA%\\FoodCoreERP\\logs\\foodcore.log");
            TextArea textArea = new TextArea(details.toString());
            textArea.setEditable(false);
            textArea.setWrapText(true);
            textArea.setMaxWidth(Double.MAX_VALUE);
            textArea.setMaxHeight(Double.MAX_VALUE);
            GridPane.setVgrow(textArea, Priority.ALWAYS);
            GridPane.setHgrow(textArea, Priority.ALWAYS);

            GridPane expContent = new GridPane();
            expContent.setMaxWidth(Double.MAX_VALUE);
            expContent.add(new Label("Detalle técnico:"), 0, 0);
            expContent.add(textArea, 0, 1);
            alert.getDialogPane().setExpandableContent(expContent);
        }
        alert.showAndWait();
    }
}
