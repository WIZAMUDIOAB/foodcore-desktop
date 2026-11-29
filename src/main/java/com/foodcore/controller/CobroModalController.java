package com.foodcore.controller;

import java.util.logging.Level;
import java.util.logging.Logger;

import com.foodcore.config.AppContainer;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Cliente;
import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DesgloseFiscal;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Venta;
import com.foodcore.security.ActorContext;
import com.foodcore.service.ClienteGestionService;
import com.foodcore.service.VentaService;
import com.foodcore.util.DialogService;
import com.foodcore.util.ToastService;
import com.foodcore.util.UiAsyncExecutor;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class CobroModalController {

    private static final Logger LOGGER = Logger.getLogger(CobroModalController.class.getName());

    @FXML private Label lblTotalCobro;
    @FXML private RadioButton rbTicket;
    @FXML private RadioButton rbBoleta;
    @FXML private RadioButton rbFactura;
    @FXML private ToggleGroup tgComprobante;
    @FXML private Label lblDocCliente;
    @FXML private TextField txtDocCliente;
    @FXML private Label lblNombreCliente;
    @FXML private TextField txtNombreCliente;
    @FXML private VBox boxDireccionCliente;
    @FXML private TextField txtDireccionCliente;
    @FXML private ComboBox<String> cmbMetodoPago;
    @FXML private TextField txtMontoRecibido;
    @FXML private Label lblVuelto;
    @FXML private Button btnCancelarCobro;

    private Integer idPedidoAsociado = null;
    private BigDecimal totalVenta = BigDecimal.ZERO;
    private BigDecimal descuentoComercial = BigDecimal.ZERO;
    private BigDecimal descuentoPuntos = BigDecimal.ZERO;
    private int puntosACanjear = 0;
    private Cliente clienteAsociado = null;
    private List<DetalleVenta> itemsVenta;
    private Runnable onVentaExitosa;
    private final AtomicBoolean cobroEnCurso = new AtomicBoolean(false);
    private String idempotencyKeyModal;
    private final VentaService ventaService;
    private final ClienteGestionService clienteGestionService;

    public CobroModalController() {
        this(AppContainer.getDefault().ventaService(),
                AppContainer.getDefault().resolve(ClienteGestionService.class));
    }

    public CobroModalController(VentaService ventaService, ClienteGestionService clienteGestionService) {
        this.ventaService = java.util.Objects.requireNonNull(ventaService, "ventaService no puede ser nulo");
        this.clienteGestionService =
                java.util.Objects.requireNonNull(clienteGestionService, "clienteGestionService no puede ser nulo");
    }

    @FXML
    public void initialize() {
        cmbMetodoPago.setItems(FXCollections.observableArrayList("EFECTIVO", "TARJETA", "YAPE_PLIN", "CREDITO_CORPORATIVO"));
        cmbMetodoPago.getSelectionModel().select("EFECTIVO");

        cmbMetodoPago.setOnAction(e -> {
            String sel = cmbMetodoPago.getValue();
            if (!"EFECTIVO".equals(sel)) {
                txtMontoRecibido.setText(totalVenta.toString());
                lblVuelto.setText("S/ 0.00");
                lblVuelto.getStyleClass().remove("fc-text-danger-bold");
                if (!lblVuelto.getStyleClass().contains("fc-text-success-bold")) {
                    lblVuelto.getStyleClass().add("fc-text-success-bold");
                }
            }
        });

        configurarSelectorComprobante();
    }

    private void configurarSelectorComprobante() {
        if (tgComprobante != null) {
            tgComprobante.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
                if (newToggle != null) {
                    aplicarModoComprobante(true);
                }
            });
        } else {
            if (rbTicket != null) {
                rbTicket.selectedProperty().addListener((obs, o, selected) -> {
                    if (selected) {
                        aplicarModoComprobante(true);
                    }
                });
            }
            if (rbBoleta != null) {
                rbBoleta.selectedProperty().addListener((obs, o, selected) -> {
                    if (selected) {
                        aplicarModoComprobante(true);
                    }
                });
            }
            if (rbFactura != null) {
                rbFactura.selectedProperty().addListener((obs, o, selected) -> {
                    if (selected) {
                        aplicarModoComprobante(true);
                    }
                });
            }
        }
        aplicarModoComprobante(false);
    }

    private void aplicarModoComprobante(boolean alCambiarSeleccion) {
        boolean esFactura = rbFactura != null && rbFactura.isSelected();
        boolean esBoleta = rbBoleta != null && rbBoleta.isSelected();
        int maxDigitos = esFactura ? 11 : (esBoleta ? 8 : 11);

        if (txtDocCliente != null) {
            String valorActual = txtDocCliente.getText() != null ? txtDocCliente.getText().trim() : "";
            txtDocCliente.setTextFormatter(new TextFormatter<>(change -> {
                String nuevo = change.getControlNewText();
                return nuevo.matches("\\d{0," + maxDigitos + "}") ? change : null;
            }));

            if (esFactura) {
                if (alCambiarSeleccion && ("00000000".equals(valorActual) || valorActual.length() == 8)) {
                    txtDocCliente.clear();
                } else {
                    txtDocCliente.setText(valorActual.length() > 11 ? valorActual.substring(0, 11) : valorActual);
                }
                txtDocCliente.setPromptText("RUC (11 dígitos)");
            } else if (esBoleta) {
                if (alCambiarSeleccion && ("00000000".equals(valorActual) || valorActual.length() > 8)) {
                    txtDocCliente.clear();
                } else if (!"00000000".equals(valorActual) && valorActual.length() <= 8) {
                    txtDocCliente.setText(valorActual);
                } else {
                    txtDocCliente.clear();
                }
                txtDocCliente.setPromptText("DNI (8 dígitos)");
            } else {
                txtDocCliente.setPromptText("00000000");
                if (valorActual.isBlank()) {
                    txtDocCliente.setText("00000000");
                }
            }
        }

        if (txtNombreCliente != null) {
            String nombreActual = txtNombreCliente.getText() != null ? txtNombreCliente.getText().trim() : "";
            if (esFactura) {
                if (alCambiarSeleccion && "CLIENTES VARIOS".equalsIgnoreCase(nombreActual)) {
                    txtNombreCliente.clear();
                }
                txtNombreCliente.setPromptText("Razón Social");
            } else if (esBoleta) {
                if (alCambiarSeleccion && "CLIENTES VARIOS".equalsIgnoreCase(nombreActual)) {
                    txtNombreCliente.clear();
                }
                txtNombreCliente.setPromptText("Nombre completo del cliente");
            } else {
                txtNombreCliente.setPromptText("CLIENTES VARIOS");
                if (nombreActual.isBlank()) {
                    txtNombreCliente.setText("CLIENTES VARIOS");
                }
            }
        }

        if (lblDocCliente != null) {
            lblDocCliente.setText(esFactura ? "RUC (11 dígitos)"
                    : (esBoleta ? "DNI (8 dígitos)" : "Documento (Opcional)"));
        }
        if (lblNombreCliente != null) {
            lblNombreCliente.setText(esFactura ? "Razón Social"
                    : (esBoleta ? "Nombre del Cliente" : "Razón Social / Nombre"));
        }
        if (boxDireccionCliente != null) {
            boxDireccionCliente.setVisible(esFactura);
            boxDireccionCliente.setManaged(esFactura);
            if (!esFactura && txtDireccionCliente != null) {
                txtDireccionCliente.clear();
            }
        }
    }

    @FXML
    public void handleCancelarCobro() {
        if (btnCancelarCobro != null && btnCancelarCobro.getScene() != null
                && btnCancelarCobro.getScene().getWindow() instanceof Stage stage) {
            stage.close();
        } else if (lblTotalCobro != null && lblTotalCobro.getScene() != null
                && lblTotalCobro.getScene().getWindow() instanceof Stage stage) {
            stage.close();
        }
    }

    public void initData(BigDecimal total, String metodoPreseleccionado, List<DetalleVenta> items, Runnable onExitosa) {
        initData(total, BigDecimal.ZERO, BigDecimal.ZERO, 0, null, metodoPreseleccionado, items, onExitosa);
    }

    public void initData(BigDecimal total,
                         BigDecimal descuentoComercial,
                         BigDecimal descuentoPuntos,
                         int puntosACanjear,
                         Cliente clienteAsociado,
                         String metodoPreseleccionado,
                         List<DetalleVenta> items,
                         Runnable onExitosa) {
        this.totalVenta = total.setScale(DesgloseFiscal.ESCALA_MONETARIA, DesgloseFiscal.MODO_REDONDEO);
        this.descuentoComercial = descuentoComercial != null ? descuentoComercial : BigDecimal.ZERO;
        this.descuentoPuntos = descuentoPuntos != null ? descuentoPuntos : BigDecimal.ZERO;
        this.puntosACanjear = Math.max(0, puntosACanjear);
        this.clienteAsociado = clienteAsociado;
        this.itemsVenta = items;
        this.onVentaExitosa = onExitosa;
        this.idempotencyKeyModal = UUID.randomUUID().toString();
        this.cobroEnCurso.set(false);

        lblTotalCobro.setText("S/ " + this.totalVenta);
        if (metodoPreseleccionado != null) {
            cmbMetodoPago.getSelectionModel().select(metodoPreseleccionado);
        }
        if (clienteAsociado != null) {
            if (clienteAsociado.getNumeroDocumento() != null && !clienteAsociado.getNumeroDocumento().isBlank()) {
                String doc = clienteAsociado.getNumeroDocumento().trim();
                if ("RUC".equalsIgnoreCase(clienteAsociado.getTipoDocumento()) || doc.length() == 11) {
                    rbFactura.setSelected(true);
                } else if (doc.length() == 8) {
                    rbBoleta.setSelected(true);
                }
                txtDocCliente.setText(doc);
            }
            if (clienteAsociado.getRazonSocial() != null && !clienteAsociado.getRazonSocial().isBlank()) {
                txtNombreCliente.setText(clienteAsociado.getRazonSocial().trim());
            }
        } else {
            aplicarModoComprobante(false);
        }
        txtMontoRecibido.setText(this.totalVenta.toString());
        handleCalcularVuelto();
    }

    public void setIdPedidoAsociado(Integer idPedidoAsociado) {
        this.idPedidoAsociado = idPedidoAsociado;
    }

    @FXML
    public void handleMontoExacto() {
        txtMontoRecibido.setText(totalVenta.toString());
        handleCalcularVuelto();
    }

    @FXML
    public void handleMontoRapido20() {
        txtMontoRecibido.setText("20.00");
        handleCalcularVuelto();
    }

    @FXML
    public void handleMontoRapido50() {
        txtMontoRecibido.setText("50.00");
        handleCalcularVuelto();
    }

    @FXML
    public void handleMontoRapido100() {
        txtMontoRecibido.setText("100.00");
        handleCalcularVuelto();
    }

    @FXML
    public void handleCalcularVuelto() {
        try {
            String texto = txtMontoRecibido.getText().trim();
            if (texto.isEmpty()) {
                lblVuelto.setText("S/ 0.00");
                return;
            }
            BigDecimal recibido = new BigDecimal(texto);
            BigDecimal vuelto = recibido.subtract(totalVenta).setScale(2, RoundingMode.HALF_UP);

            lblVuelto.setText("S/ " + vuelto);
            if (vuelto.compareTo(BigDecimal.ZERO) < 0) {
                lblVuelto.getStyleClass().remove("fc-text-success-bold");
                if (!lblVuelto.getStyleClass().contains("fc-text-danger-bold")) {
                    lblVuelto.getStyleClass().add("fc-text-danger-bold");
                }
            } else {
                lblVuelto.getStyleClass().remove("fc-text-danger-bold");
                if (!lblVuelto.getStyleClass().contains("fc-text-success-bold")) {
                    lblVuelto.getStyleClass().add("fc-text-success-bold");
                }
            }
        } catch (NumberFormatException e) {
            lblVuelto.setText("Inválido");
        }
    }

    @FXML
    public void handleConfirmarCobro(ActionEvent event) {
        if (!cobroEnCurso.compareAndSet(false, true)) {
            return;
        }
        try {
            String metodo = cmbMetodoPago.getValue();
            BigDecimal recibido = new BigDecimal(txtMontoRecibido.getText().trim())
                .setScale(DesgloseFiscal.ESCALA_MONETARIA, DesgloseFiscal.MODO_REDONDEO);

            // Desglose e invariantes mediante Value Object de Dominio (IGV se calcula antes del canje de puntos)
            BigDecimal baseAntesCanje = totalVenta.add(descuentoPuntos != null ? descuentoPuntos : BigDecimal.ZERO);
            DesgloseFiscal desgloseFiscal = DesgloseFiscal.desdeTotalConImpuestos(baseAntesCanje);
            DesgloseFiscal desgloseCobro = totalVenta.compareTo(BigDecimal.ZERO) > 0
                    ? DesgloseFiscal.desdeTotalConImpuestos(totalVenta)
                    : desgloseFiscal;
            BigDecimal vuelto = totalVenta.compareTo(BigDecimal.ZERO) > 0
                    ? desgloseCobro.calcularVuelto(recibido, metodo)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

            String tipoComp = "TICKET";
            String serie = "TCK";
            if (rbBoleta.isSelected()) {
                tipoComp = "BOLETA";
                serie = "B001";
            } else if (rbFactura.isSelected()) {
                tipoComp = "FACTURA";
                serie = "F001";
            }

            // Validar requisitos tributarios SUNAT (RUC 11 dígitos en Factura, DNI 8 en Boleta)
            DesgloseFiscal.validarRequisitosComprobante(tipoComp, txtDocCliente.getText(), txtNombreCliente.getText());

            String numero = String.format("%06d", (int) (System.currentTimeMillis() % 1000000));
            int idUsuario = ActorContext.requireSessionUserId("confirmarCobroModal");
            Integer idClienteVenta = clienteAsociado != null && clienteAsociado.getIdCliente() > 0
                    ? clienteAsociado.getIdCliente()
                    : null;

            Venta venta = new Venta(
                0,
                idPedidoAsociado,
                1,
                idUsuario,
                idClienteVenta,
                desgloseFiscal.getSubtotalGravado(),
                desgloseFiscal.getIgv(),
                totalVenta,
                metodo,
                recibido,
                vuelto
            );
            venta.setDescuento(descuentoComercial);
            venta.setDescuentoPuntos(descuentoPuntos);
            venta.setPuntosACanjear(puntosACanjear);
            if (idempotencyKeyModal == null || idempotencyKeyModal.isBlank()) {
                idempotencyKeyModal = UUID.randomUUID().toString();
            }
            venta.setIdempotencyKey(idempotencyKeyModal);

            ComprobantePago comprobante = new ComprobantePago(0, 0, tipoComp, serie, numero, totalVenta);

            // Registro transaccional ACID en BD, descuento de insumos, puntos CRM, CxC corporativa y cierre de comanda si aplica
            final String docCliente = txtDocCliente.getText() != null ? txtDocCliente.getText().trim() : "";
            final String nombreCliente = txtNombreCliente.getText() != null ? txtNombreCliente.getText().trim() : "";
            final List<DetalleVenta> itemsCopia = itemsVenta != null ? new java.util.ArrayList<>(itemsVenta) : List.of();
            final javafx.scene.Node triggerNode = event != null && event.getSource() instanceof javafx.scene.Node n ? n : null;
            if (triggerNode != null) {
                triggerNode.setDisable(true);
            }

            UiAsyncExecutor.ejecutarVoidAsync(
                () -> {
                    if ("CREDITO_CORPORATIVO".equalsIgnoreCase(metodo)) {
                        // Persiste Venta + CuentaPorCobrar atómicamente en la misma transacción JDBC
                        ventaService.registrarVentaConCreditoCorporativo(
                                venta, itemsCopia, comprobante, docCliente, nombreCliente);
                    } else {
                        if (venta.getIdCliente() == null && !docCliente.isBlank() && !"00000000".equals(docCliente)) {
                            try {
                                clienteGestionService.buscarPorDniOTelefono(docCliente)
                                        .ifPresent(c -> venta.setIdCliente(c.getIdCliente()));
                            } catch (Exception ex) {
                                LOGGER.log(Level.FINE, "No se pudo resolver cliente por documento", ex);
                            }
                        }
                        ventaService.registrarVenta(venta, itemsCopia, comprobante);
                    }
                },
                () -> {
                    cobroEnCurso.set(false);
                    if (triggerNode != null) {
                        triggerNode.setDisable(false);
                    }
                    mostrarTicketImpresion(comprobante, venta, recibido, vuelto);
                    if (onVentaExitosa != null) {
                        onVentaExitosa.run();
                    }
                    if (lblTotalCobro != null && lblTotalCobro.getScene() != null
                            && lblTotalCobro.getScene().getWindow() instanceof Stage stage) {
                        stage.close();
                    }
                },
                error -> {
                    cobroEnCurso.set(false);
                    if (triggerNode != null) {
                        triggerNode.setDisable(false);
                    }
                    if (error instanceof NegocioException) {
                        mostrarAlerta("Validación de Negocio / Fiscal", error.getMessage(), Alert.AlertType.WARNING);
                    } else {
                        mostrarAlerta("Error al Registrar Venta", error != null ? error.getMessage() : "desconocido", Alert.AlertType.ERROR);
                    }
                }
            );

        } catch (NumberFormatException e) {
            cobroEnCurso.set(false);
            mostrarAlerta("Validación", "Ingrese un monto recibido numérico válido.", Alert.AlertType.WARNING);
        } catch (NegocioException ne) {
            cobroEnCurso.set(false);
            mostrarAlerta("Validación de Negocio / Fiscal", ne.getMessage(), Alert.AlertType.WARNING);
        } catch (RuntimeException exRt) {
            cobroEnCurso.set(false);
            mostrarAlerta("Error de Validación / Sesión", exRt.getMessage(), Alert.AlertType.ERROR);
        }
    }

    private void mostrarTicketImpresion(ComprobantePago comp, Venta venta, BigDecimal recibido, BigDecimal vuelto) {
        StringBuilder sb = new StringBuilder();
        sb.append("====================================================\n");
        sb.append("               FAST FOOD S.A.C.\n");
        sb.append("         RUC: 20608912345 - TELF: 987654321\n");
        sb.append("            Local: Av. Principal 123 - Lima\n");
        sb.append("====================================================\n");
        sb.append(comp.getTipoComprobante()).append(": ").append(comp.getNumeroCompleto()).append("\n");
        sb.append("Fecha: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))).append("\n");
        sb.append("Cliente: ").append(txtNombreCliente.getText().trim()).append("\n");
        sb.append("Documento: ").append(txtDocCliente.getText().trim()).append("\n");
        sb.append("----------------------------------------------------\n");
        sb.append(String.format("%-28s %4s %9s%n", "PRODUCTO", "CANT", "TOTAL"));
        sb.append("----------------------------------------------------\n");
        for (DetalleVenta dv : itemsVenta) {
            sb.append(String.format("%-28s %4d  S/ %6.2f%n", dv.getNombreProducto(), dv.getCantidad(), dv.getSubtotal()));
        }
        sb.append("----------------------------------------------------\n");
        sb.append(String.format("%-34s S/ %7.2f%n", "SUBTOTAL:", venta.getSubtotal()));
        sb.append(String.format("%-34s S/ %7.2f%n", "IGV (18%):", venta.getIgv()));
        if (venta.getDescuento() != null && venta.getDescuento().compareTo(BigDecimal.ZERO) > 0) {
            sb.append(String.format("%-34s -S/ %6.2f%n", "DESC. APLICADO:", venta.getDescuento()));
        }
        if (venta.getDescuentoPuntos() != null && venta.getDescuentoPuntos().compareTo(BigDecimal.ZERO) > 0) {
            sb.append(String.format("%-34s -S/ %6.2f%n", "CANJE PUNTOS (SIN IGV):", venta.getDescuentoPuntos()));
        }
        sb.append(String.format("%-34s S/ %7.2f%n", "TOTAL A PAGAR:", venta.getTotal()));
        sb.append("----------------------------------------------------\n");
        sb.append(String.format("%-34s %s%n", "MÉTODO DE PAGO:", venta.getMetodoPago()));
        sb.append(String.format("%-34s S/ %7.2f%n", "IMPORTE RECIBIDO:", recibido));
        sb.append(String.format("%-34s S/ %7.2f%n", "VUELTO / CAMBIO:", vuelto));
        sb.append("====================================================\n");
        sb.append("           ¡GRACIAS POR SU PREFERENCIA!\n");
        sb.append("         Insumos descontados de inventario\n");
        sb.append("====================================================\n");

        Alert ticketAlert = DialogService.crearAlerta(
                Alert.AlertType.INFORMATION,
                "Comprobante Electrónico Emitido",
                "Venta Exitosa #" + venta.getIdVenta() + " - " + comp.getNumeroCompleto(),
                "");

        TextArea textArea = new TextArea(sb.toString());
        textArea.setEditable(false);
        textArea.setWrapText(true);
        textArea.getStyleClass().add("fc-ticket-preview-mono");
        textArea.setPrefWidth(420);
        textArea.setPrefHeight(380);

        ticketAlert.getDialogPane().setContent(textArea);
        ticketAlert.showAndWait();
    }

    private void mostrarAlerta(String titulo, String mensaje, Alert.AlertType tipo) {
        ToastService.mostrarPorAlertType(tipo, titulo + ": " + mensaje);
    }

    TextField getTxtMontoRecibido() {
        return txtMontoRecibido;
    }

    String getIdempotencyKeyModal() {
        return idempotencyKeyModal;
    }
}
