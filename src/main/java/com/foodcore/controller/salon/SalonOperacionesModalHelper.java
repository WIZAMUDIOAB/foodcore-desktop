package com.foodcore.controller.salon;

import com.foodcore.model.Pedido;
import com.foodcore.util.DialogService;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/**
 * Constructor de modales flotantes enriquecidos para Operaciones de Salón y Split de Cuenta
 * mediante {@link DialogService} (título explícito, badge de acción, subtítulo y botones claros).
 */
public final class SalonOperacionesModalHelper {

    public enum AccionMesaOcupada {
        AGREGAR_PLATOS,
        TRANSFERIR_MESA,
        UNIR_MESAS,
        PRE_CUENTA,
        COBRAR_MESA
    }

    private SalonOperacionesModalHelper() {
    }

    public static Optional<AccionMesaOcupada> mostrarModalOperacionesMesa(String mesa, Pedido pedido) {
        Dialog<AccionMesaOcupada> dialog = DialogService.crearDialogo(
                "Operaciones de Mesa — Mesa " + mesa,
                null);
        VBox root = construirContenedorCabecera(
                "OPERACIONES DE MESA",
                "badge-pill-accent",
                "Mesa " + mesa + " · Gestión Operativa",
                "Comanda #" + pedido.getIdPedido()
                        + " · Estado: " + (pedido.getEstado() != null ? pedido.getEstado() : "OCUPADA")
                        + " · Total actual: S/ " + formatearMonto(pedido.getTotal()));

        Label lblGuia = new Label("Seleccione la operación que desea realizar con esta mesa:");
        lblGuia.getStyleClass().add("text-secondary");
        lblGuia.setWrapText(true);

        Button btnAgregar = crearBotonAccionModal("Agregar Platos a la Comanda", "btn-secondary");
        Button btnTransferir = crearBotonAccionModal("Transferir Mesa a Otro Espacio", "btn-secondary");
        Button btnUnir = crearBotonAccionModal("Unir Mesas en Una Sola Cuenta", "btn-secondary");
        Button btnPreCuenta = crearBotonAccionModal("Emitir Pre-Cuenta de Consumo", "btn-secondary");
        Button btnCobrar = crearBotonAccionModal("Cobrar Mesa y Emitir Comprobante", "btn-primary");

        final AccionMesaOcupada[] seleccion = new AccionMesaOcupada[1];
        btnAgregar.setOnAction(ev -> {
            seleccion[0] = AccionMesaOcupada.AGREGAR_PLATOS;
            dialog.setResult(AccionMesaOcupada.AGREGAR_PLATOS);
            dialog.close();
        });
        btnTransferir.setOnAction(ev -> {
            seleccion[0] = AccionMesaOcupada.TRANSFERIR_MESA;
            dialog.setResult(AccionMesaOcupada.TRANSFERIR_MESA);
            dialog.close();
        });
        btnUnir.setOnAction(ev -> {
            seleccion[0] = AccionMesaOcupada.UNIR_MESAS;
            dialog.setResult(AccionMesaOcupada.UNIR_MESAS);
            dialog.close();
        });
        btnPreCuenta.setOnAction(ev -> {
            seleccion[0] = AccionMesaOcupada.PRE_CUENTA;
            dialog.setResult(AccionMesaOcupada.PRE_CUENTA);
            dialog.close();
        });
        btnCobrar.setOnAction(ev -> {
            seleccion[0] = AccionMesaOcupada.COBRAR_MESA;
            dialog.setResult(AccionMesaOcupada.COBRAR_MESA);
            dialog.close();
        });

        HBox fila1 = new HBox(10.0, btnAgregar, btnPreCuenta);
        HBox fila2 = new HBox(10.0, btnTransferir, btnUnir);
        root.getChildren().addAll(lblGuia, fila1, fila2, btnCobrar);

        dialog.getDialogPane().setContent(root);
        dialog.getDialogPane().getButtonTypes().setAll(new ButtonType("Cerrar", ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.setResultConverter(bt -> seleccion[0]);
        return dialog.showAndWait();
    }

    public static Optional<String> mostrarSelectorMesaModal(
            String badgeTexto,
            String badgeStyleClass,
            String tituloGrande,
            String subtitulo,
            String etiquetaCombo,
            List<String> opcionesMesas,
            String textoConfirmar) {
        if (opcionesMesas == null || opcionesMesas.isEmpty()) {
            return Optional.empty();
        }
        Dialog<String> dialog = DialogService.crearDialogo(tituloGrande, null);
        VBox root = construirContenedorCabecera(badgeTexto, badgeStyleClass, tituloGrande, subtitulo);

        ComboBox<String> cmbMesas = new ComboBox<>(FXCollections.observableArrayList(opcionesMesas));
        cmbMesas.getSelectionModel().selectFirst();
        cmbMesas.getStyleClass().add("form-combo-box");
        cmbMesas.setMaxWidth(Double.MAX_VALUE);

        VBox campo = DialogService.construirCampoModal(etiquetaCombo, cmbMesas);
        root.getChildren().add(campo);

        ButtonType btnConfirmar = new ButtonType(textoConfirmar, ButtonBar.ButtonData.OK_DONE);
        ButtonType btnCancelar = new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().setContent(root);
        dialog.getDialogPane().getButtonTypes().setAll(btnCancelar, btnConfirmar);
        dialog.setResultConverter(bt -> bt == btnConfirmar ? cmbMesas.getValue() : null);
        return dialog.showAndWait();
    }

    public static Optional<String> seleccionarModalidadSplit(List<String> modalidades, String predeterminada) {
        if (modalidades == null || modalidades.isEmpty()) {
            return Optional.empty();
        }
        Dialog<String> dialog = DialogService.crearDialogo("Dividir Cuenta", null);
        VBox root = construirContenedorCabecera(
                "DIVIDIR CUENTA (SPLIT)",
                "badge-pill-warning",
                "Dividir Cuenta de Consumo",
                "Elija cómo repartir el total de la comanda entre los comensales para generar los comprobantes.");

        ComboBox<String> cmbModalidad = new ComboBox<>(FXCollections.observableArrayList(modalidades));
        cmbModalidad.setValue(predeterminada != null && modalidades.contains(predeterminada)
                ? predeterminada : modalidades.get(0));
        cmbModalidad.getStyleClass().add("form-combo-box");
        cmbModalidad.setMaxWidth(Double.MAX_VALUE);

        root.getChildren().add(DialogService.construirCampoModal("Modalidad de División:", cmbModalidad));

        ButtonType btnDividir = new ButtonType("Confirmar División de Cuenta", ButtonBar.ButtonData.OK_DONE);
        ButtonType btnCancelar = new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().setContent(root);
        dialog.getDialogPane().getButtonTypes().setAll(btnCancelar, btnDividir);
        dialog.setResultConverter(bt -> bt == btnDividir ? cmbModalidad.getValue() : null);
        return dialog.showAndWait();
    }

    private static VBox construirContenedorCabecera(
            String badgeTexto,
            String badgeStyleClass,
            String tituloGrande,
            String subtitulo) {
        VBox root = new VBox(14.0);
        root.setPadding(new Insets(18.0, 22.0, 14.0, 22.0));
        root.setPrefWidth(480.0);

        Label badge = new Label(badgeTexto);
        badge.getStyleClass().add(badgeStyleClass);
        badge.setMinWidth(Region.USE_PREF_SIZE);

        Label lblTitulo = new Label(tituloGrande);
        lblTitulo.getStyleClass().add("h2");
        lblTitulo.setWrapText(true);

        Label lblSub = new Label(subtitulo);
        lblSub.getStyleClass().add("text-secondary");
        lblSub.setWrapText(true);

        root.getChildren().addAll(badge, lblTitulo, lblSub);
        return root;
    }

    private static Button crearBotonAccionModal(String texto, String styleClass) {
        Button btn = new Button(texto);
        btn.getStyleClass().add(styleClass);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(btn, Priority.ALWAYS);
        return btn;
    }

    private static BigDecimal formatearMonto(BigDecimal total) {
        return total != null
                ? total.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }
}
