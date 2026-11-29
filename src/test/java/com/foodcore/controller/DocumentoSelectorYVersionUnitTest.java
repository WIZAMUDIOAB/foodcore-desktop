package com.foodcore.controller;

import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Usuario;
import com.foodcore.model.Venta;
import com.foodcore.model.dto.PagoSplit;
import com.foodcore.model.dto.ResultadoDevolucionParcial;
import com.foodcore.model.dto.ResultadoReimpresion;
import com.foodcore.model.dto.SubcuentaItems;
import com.foodcore.security.SesionUsuario;
import com.foodcore.service.ClienteGestionService;
import com.foodcore.service.FidelizacionService;
import com.foodcore.service.FinanzasService;
import com.foodcore.service.ImpresoraTermicaService;
import com.foodcore.service.VentaService;
import com.foodcore.support.JavaFxTestSupport;
import com.foodcore.util.AppVersion;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentoSelectorYVersionUnitTest {

    @BeforeAll
    static void iniciarFx() {
        JavaFxTestSupport.iniciarToolkit();
    }

    @Test
    @DisplayName("AppVersion carga versión 5.9.0 desde application.properties")
    void appVersionResuelveTagCorrecto() {
        assertEquals("5.9.0", AppVersion.version());
        assertEquals("v5.9.0", AppVersion.displayTag());
        assertTrue(AppVersion.appTitle("Panel").contains("v5.9.0"));
    }

    @Test
    @DisplayName("CobroModalView actualiza dinámicamente DNI/RUC, Dirección Fiscal y longitud máxima sin pegarse")
    void cobroModalCambiaEntreTicketBoletaYFacturaDinamicamente() throws Exception {
        VentaService fakeVentaService = new VentaService() {
            @Override public Venta procesarCobroVenta(Venta v, List<DetalleVenta> d, ComprobantePago c) { return v; }
            @Override public BigDecimal calcularDescuentoAutorizado(BigDecimal t, BigDecimal v, boolean p, SesionUsuario s) { return BigDecimal.ZERO; }
            @Override public Venta registrarVenta(Venta v, List<DetalleVenta> d, ComprobantePago c) { return v; }
            @Override public Venta registrarVentaConCreditoCorporativo(Venta v, List<DetalleVenta> d, ComprobantePago c, String doc, String nom) { return v; }
            @Override public Venta registrarVentaDividida(Venta v, List<DetalleVenta> d, ComprobantePago c, List<PagoSplit> p) { return v; }
            @Override public List<Venta> dividirCuentaPorItems(List<SubcuentaItems> s, int u) { return List.of(); }
            @Override public void anularVenta(int id, boolean p, SesionUsuario s, String m) { }
            @Override public Usuario anularVentaConSupervisor(int id, boolean p, SesionUsuario s, String pin, String m) { return null; }
            @Override public List<Venta> listarVentasHistorial(LocalDate d, LocalDate h, String q) { return List.of(); }
            @Override public List<DetalleVenta> listarDetallesVenta(int id) { return List.of(); }
            @Override public ResultadoDevolucionParcial devolverItemsParcial(int id, List<Integer> ids, SesionUsuario s, String m) { return null; }
            @Override public ResultadoReimpresion reimprimirComprobante(int id, SesionUsuario s, ImpresoraTermicaService i) { return null; }
        };

        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/CobroModalView.fxml"));
                loader.setControllerFactory(type ->
                        new CobroModalController(fakeVentaService, new ClienteGestionService(null)));
                Parent root = loader.load();
                new Scene(root, 600, 720);
                root.applyCss();
                root.layout();

                RadioButton rbTicket = buscarPorId(root, "rbTicket", RadioButton.class);
                RadioButton rbBoleta = buscarPorId(root, "rbBoleta", RadioButton.class);
                RadioButton rbFactura = buscarPorId(root, "rbFactura", RadioButton.class);
                Label lblDoc = buscarPorId(root, "lblDocCliente", Label.class);
                Label lblNom = buscarPorId(root, "lblNombreCliente", Label.class);
                TextField txtDoc = buscarPorId(root, "txtDocCliente", TextField.class);
                VBox boxDir = buscarPorId(root, "boxDireccionCliente", VBox.class);

                assertTrue(rbTicket.isSelected());
                assertEquals("00000000", txtDoc.getText());
                assertFalse(boxDir.isVisible());

                rbBoleta.setSelected(true);
                assertEquals("DNI (8 dígitos)", lblDoc.getText());
                assertEquals("Nombre del Cliente", lblNom.getText());
                assertEquals("", txtDoc.getText());
                assertFalse(boxDir.isVisible());
                txtDoc.setText("12345678901");
                assertEquals("", txtDoc.getText());
                txtDoc.setText("74185296");
                assertEquals("74185296", txtDoc.getText());

                rbFactura.setSelected(true);
                assertEquals("RUC (11 dígitos)", lblDoc.getText());
                assertEquals("Razón Social", lblNom.getText());
                assertTrue(boxDir.isVisible());
                assertEquals("", txtDoc.getText());
                txtDoc.setText("20608912345");
                assertEquals("20608912345", txtDoc.getText());

                rbBoleta.setSelected(true);
                assertEquals("DNI (8 dígitos)", lblDoc.getText());
                assertFalse(boxDir.isVisible());
                assertEquals("", txtDoc.getText());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    @Test
    @DisplayName("ClientesView actualiza dinámicamente selector DNI/RUC, etiquetas y límite de dígitos")
    @SuppressWarnings("unchecked")
    void clientesModalCambiaEntreDniYRucDinamicamente() throws Exception {
        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/ClientesView.fxml"));
                loader.setControllerFactory(type -> new ClientesController(
                        new ClienteGestionService(null),
                        new FinanzasService(),
                        new FidelizacionService()));
                Parent root = loader.load();
                new Scene(root, 1280, 768);
                root.applyCss();
                root.layout();

                ComboBox<String> cbTipoDoc = buscarPorId(root, "cbModalTipoDoc", ComboBox.class);
                Label lblNum = buscarPorId(root, "lblModalNumeroDoc", Label.class);
                Label lblRazon = buscarPorId(root, "lblModalRazonSocial", Label.class);
                TextField txtNum = buscarPorId(root, "txtModalNumeroDoc", TextField.class);

                assertEquals("RUC", cbTipoDoc.getValue());
                assertEquals("Número de RUC (11 dígitos)", lblNum.getText());
                assertEquals("Razón Social", lblRazon.getText());
                txtNum.setText("20123456789");
                assertEquals("20123456789", txtNum.getText());

                cbTipoDoc.setValue("DNI");
                assertEquals("Número de DNI (8 dígitos)", lblNum.getText());
                assertEquals("Nombre Completo", lblRazon.getText());
                assertEquals("", txtNum.getText());
                txtNum.setText("123456789");
                assertEquals("", txtNum.getText());
                txtNum.setText("44556677");
                assertEquals("44556677", txtNum.getText());

                cbTipoDoc.setValue("RUC");
                assertEquals("Número de RUC (11 dígitos)", lblNum.getText());
                assertEquals("Razón Social", lblRazon.getText());
                assertEquals("", txtNum.getText());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static <T> T buscarPorId(javafx.scene.Node root, String id, Class<T> type) {
        if (root == null) {
            return null;
        }
        if (id.equals(root.getId()) && type.isInstance(root)) {
            return type.cast(root);
        }
        if (root instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) {
            T hit = buscarPorId(sp.getContent(), id, type);
            if (hit != null) {
                return hit;
            }
        }
        if (root instanceof javafx.scene.control.TabPane tp) {
            for (javafx.scene.control.Tab tab : tp.getTabs()) {
                T hit = buscarPorId(tab.getContent(), id, type);
                if (hit != null) {
                    return hit;
                }
            }
        }
        if (root instanceof Parent parent) {
            for (javafx.scene.Node child : parent.getChildrenUnmodifiable()) {
                T hit = buscarPorId(child, id, type);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }
}
