package com.foodcore.controller;

import com.foodcore.config.ZeroConfigBootstrap;
import com.foodcore.util.DialogService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Asistente gráfico de primer inicio cuando no existe distribución MySQL embebida
 * ni configuración previa en {@code config.properties} o variables de entorno.
 */
public final class ExternalDbWizardDialog {

    private static final Logger LOGGER = Logger.getLogger(ExternalDbWizardDialog.class.getName());

    private ExternalDbWizardDialog() {
    }

    /**
     * Abre el asistente en el JavaFX Application Thread y espera la confirmación del usuario.
     */
    public static boolean showAndWaitFromBackground() throws InterruptedException {
        if (Platform.isFxApplicationThread()) {
            return showAndWaitOnFx();
        }
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        UiAsyncExecutor.runOnFx(() -> {
            try {
                future.complete(showAndWaitOnFx());
            } catch (RuntimeException ex) {
                future.completeExceptionally(ex);
            }
        });
        try {
            return Boolean.TRUE.equals(future.get());
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Error ejecutando asistente de base de datos.", cause);
        }
    }

    private static boolean showAndWaitOnFx() {
        Dialog<Boolean> dialog = DialogService.crearDialogo(
                "Configuración Inicial de Base de Datos — FoodCore ERP",
                "Conectar a servidor MySQL 8.0 externo");

        TextField txtHost = new TextField("127.0.0.1");
        TextField txtPort = new TextField("3306");
        TextField txtDbName = new TextField("foodcore");
        ComboBox<String> cmbSsl = new ComboBox<>();
        cmbSsl.getItems().addAll("REQUIRED", "VERIFY_CA", "VERIFY_IDENTITY");
        cmbSsl.setValue("REQUIRED");
        TextField txtAppUser = new TextField("foodcore_app");
        PasswordField txtAppPass = new PasswordField();
        TextField txtMigUser = new TextField("foodcore_migrator");
        PasswordField txtMigPass = new PasswordField();

        Label lblEstado = new Label("Complete los datos de conexión y pruebe antes de guardar.");
        lblEstado.setWrapText(true);
        Button btnProbar = new Button("Probar Conexión");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(16));
        grid.setPrefWidth(480);

        int row = 0;
        addRow(grid, row++, "Servidor (Host):", txtHost);
        addRow(grid, row++, "Puerto:", txtPort);
        addRow(grid, row++, "Base de Datos:", txtDbName);
        addRow(grid, row++, "TLS / SSL Mode:", cmbSsl);
        addRow(grid, row++, "Usuario App (DML):", txtAppUser);
        addRow(grid, row++, "Contraseña App:", txtAppPass);
        addRow(grid, row++, "Usuario Migrador (DDL):", txtMigUser);
        addRow(grid, row++, "Contraseña Migrador:", txtMigPass);

        HBox actionRow = new HBox(10, btnProbar, lblEstado);
        HBox.setHgrow(lblEstado, Priority.ALWAYS);
        VBox box = new VBox(12,
                new Label("No se detectó MySQL portable embebido. Ingrese las credenciales del servidor MySQL 8.0:"),
                grid,
                actionRow);
        dialog.getDialogPane().setContent(box);

        ButtonType btnGuardar = new ButtonType("Guardar y Continuar", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(btnGuardar, ButtonType.CANCEL);

        btnProbar.setOnAction(ev -> {
            Properties props = construirPropiedadesDesdeFormulario(
                    txtHost, txtPort, txtDbName, cmbSsl, txtAppUser, txtAppPass, txtMigUser, txtMigPass);
            btnProbar.setDisable(true);
            lblEstado.setText("Probando conexión TLS con MySQL...");
            UiAsyncExecutor.ejecutarAsync(
                () -> ZeroConfigBootstrap.testExternalDatabaseConnection(props),
                ok -> {
                    btnProbar.setDisable(false);
                    lblEstado.setText(Boolean.TRUE.equals(ok)
                            ? "Conexión exitosa para usuario App y Migrador."
                            : "La conexión no respondió correctamente.");
                },
                ex -> {
                    btnProbar.setDisable(false);
                    lblEstado.setText("Error: " + (ex != null ? ex.getMessage() : "no se pudo conectar"));
                }
            );
        });

        Button okBtn = (Button) dialog.getDialogPane().lookupButton(btnGuardar);
        okBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            Properties props = construirPropiedadesDesdeFormulario(
                    txtHost, txtPort, txtDbName, cmbSsl, txtAppUser, txtAppPass, txtMigUser, txtMigPass);
            try {
                ZeroConfigBootstrap.saveExternalDatabaseConfig(props);
            } catch (IOException | RuntimeException ex) {
                LOGGER.log(Level.WARNING, "Validación fallida en asistente de BD externa", ex);
                lblEstado.setText("Configuración inválida: " + ex.getMessage());
                ev.consume();
            }
        });

        dialog.setResultConverter(btn -> btn == btnGuardar);
        Optional<Boolean> result = dialog.showAndWait();
        return result.orElse(Boolean.FALSE);
    }

    private static void addRow(GridPane grid, int row, String labelText, javafx.scene.Node field) {
        grid.add(new Label(labelText), 0, row);
        GridPane.setHgrow(field, Priority.ALWAYS);
        grid.add(field, 1, row);
    }

    private static Properties construirPropiedadesDesdeFormulario(
            TextField txtHost,
            TextField txtPort,
            TextField txtDbName,
            ComboBox<String> cmbSsl,
            TextField txtAppUser,
            PasswordField txtAppPass,
            TextField txtMigUser,
            PasswordField txtMigPass) {
        Properties props = new Properties();
        props.setProperty("db.host", txtHost.getText().trim());
        props.setProperty("db.port", txtPort.getText().trim());
        props.setProperty("db.name", txtDbName.getText().trim());
        props.setProperty("db.sslMode", cmbSsl.getValue() != null ? cmbSsl.getValue() : "REQUIRED");
        props.setProperty("db.serverTimezone", "America/Lima");
        props.setProperty("db.user", txtAppUser.getText().trim());
        props.setProperty("db.password", txtAppPass.getText());
        props.setProperty("db.migrator.user", txtMigUser.getText().trim());
        props.setProperty("db.migrator.password", txtMigPass.getText());
        return props;
    }
}
