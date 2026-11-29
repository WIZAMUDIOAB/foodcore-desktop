package com.foodcore.controller;

import com.foodcore.model.Categoria;
import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.model.Receta;
import com.foodcore.model.Usuario;
import com.foodcore.security.SesionManager;
import com.foodcore.security.TotpService;
import com.foodcore.service.AuditoriaConsultaService;
import com.foodcore.service.AuthService;
import com.foodcore.service.MantenimientoService;
import com.foodcore.service.OnboardingService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Valida que {@link MantenimientoBDController} y {@link LoginController} ejecuten todas sus rutas de
 * persistencia, auditoría, onboarding y diagnóstico fuera del JavaFX Application Thread (PR-33).
 */
class MantenimientoAndLoginAsyncUnitTest {

    @BeforeAll
    static void initToolkit() {
        JavaFxTestSupport.iniciarToolkit();
    }

    @AfterEach
    void limpiarSesion() {
        AuthService.logout();
        SesionManager.cerrarSesion();
    }

    @Test
    void mantenimientoBdEjecutaEscriturasYDiagnosticoFueraDeFxatYRehabilitaBoton() throws Exception {
        CountDownLatch guardarEnVuelo = new CountDownLatch(1);
        CountDownLatch liberarGuardar = new CountDownLatch(1);
        AtomicBoolean guardarOffFx = new AtomicBoolean(false);
        AtomicBoolean alternarOffFx = new AtomicBoolean(false);
        AtomicBoolean insumoOffFx = new AtomicBoolean(false);
        AtomicBoolean ajusteOffFx = new AtomicBoolean(false);
        AtomicBoolean recetaOffFx = new AtomicBoolean(false);
        AtomicBoolean eliminarRecetaOffFx = new AtomicBoolean(false);
        AtomicBoolean pingOffFx = new AtomicBoolean(false);
        AtomicBoolean recargarPoolOffFx = new AtomicBoolean(false);
        AtomicInteger llamadasGuardarProd = new AtomicInteger(0);

        Categoria cat = new Categoria(1, "Fondos", "F", true);
        Producto prod = new Producto(10, 1, "PL-10", "Lomo", "Desc", new BigDecimal("35.00"), BigDecimal.ZERO, true);
        Insumo insumo = new Insumo(20, "INS-20", "Lomo Fino", "KG", new BigDecimal("5.00"), BigDecimal.ONE,
                new BigDecimal("22.00"));
        Receta receta = new Receta(30, 10, 20L, new BigDecimal("0.250"));
        receta.setNombreInsumo("Lomo Fino");
        receta.setUnidadMedidaInsumo("KG");

        MantenimientoService fakeService = new MantenimientoService() {
            @Override
            public List<Categoria> listarCategorias() {
                return List.of(cat);
            }

            @Override
            public List<Producto> listarProductos() {
                return List.of(prod);
            }

            @Override
            public List<Insumo> listarInsumos() {
                return List.of(insumo);
            }

            @Override
            public List<Receta> listarRecetaPorProducto(int idProducto) {
                return List.of(receta);
            }

            @Override
            public void guardarProducto(Producto p) {
                guardarOffFx.set(!Platform.isFxApplicationThread());
                if (llamadasGuardarProd.incrementAndGet() == 1) {
                    guardarEnVuelo.countDown();
                    try {
                        if (!liberarGuardar.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timeout esperando guardarProducto");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                }
            }

            @Override
            public void alternarDisponibilidadProducto(int idProducto, boolean disponible) {
                alternarOffFx.set(!Platform.isFxApplicationThread());
            }

            @Override
            public void guardarInsumo(Insumo i) {
                insumoOffFx.set(!Platform.isFxApplicationThread());
            }

            @Override
            public void registrarAjusteStock(long idInsumo, BigDecimal nuevoStock, String motivo) {
                ajusteOffFx.set(!Platform.isFxApplicationThread());
            }

            @Override
            public void asociarInsumoAReceta(int idProducto, long idInsumo, BigDecimal cantidad) {
                recetaOffFx.set(!Platform.isFxApplicationThread());
            }

            @Override
            public void eliminarInsumoDeReceta(int idReceta) {
                eliminarRecetaOffFx.set(!Platform.isFxApplicationThread());
            }

            @Override
            public boolean verificarSaludBD() {
                pingOffFx.set(!Platform.isFxApplicationThread());
                return true;
            }

            @Override
            public void inicializarPool() {
                recargarPoolOffFx.set(!Platform.isFxApplicationThread());
            }

            @Override
            public String obtenerJdbcUrlInfo() {
                return "jdbc:mysql://localhost:3306/foodcore_test";
            }

            @Override
            public String obtenerMetricasPool() {
                return "Activas=1 Inactivas=2";
            }
        };

        AtomicReference<Parent> rootRef = new AtomicReference<>();
        AtomicReference<MantenimientoBDController> ctrlRef = new AtomicReference<>();
        Button triggerBtn = new Button("Acción");
        try {
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                try {
                    FXMLLoader loader = new FXMLLoader(
                            getClass().getResource("/com/foodcore/view/MantenimientoBDView.fxml"));
                    loader.setControllerFactory(type -> new MantenimientoBDController(fakeService));
                    Parent root = loader.load();
                    new Scene(root, 1080, 720);
                    rootRef.set(root);
                    ctrlRef.set(loader.getController());
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });

            MantenimientoBDController ctrl = ctrlRef.get();
            Parent root = rootRef.get();
            JavaFxTestSupport.awaitCondition(() -> !((TableView<?>) root.lookup("#tblProductos")).getItems().isEmpty(),
                    5L, "Debe cargar catálogo inicial de productos de forma asíncrona");

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                ((TextField) root.lookup("#txtProdCodigo")).setText("PL-99");
                ((TextField) root.lookup("#txtProdNombre")).setText("Ceviche Clásico");
                @SuppressWarnings("unchecked")
                ComboBox<Categoria> cmbCat = (ComboBox<Categoria>) root.lookup("#cmbProdCategoria");
                cmbCat.getSelectionModel().select(cat);
                ((TextField) root.lookup("#txtProdPrecio")).setText("32.50");
                ctrl.handleGuardarProducto(new ActionEvent(triggerBtn, null));
                assertTrue(triggerBtn.isDisabled(), "El botón debe deshabilitarse durante la operación");
                ctrl.handleGuardarProducto(new ActionEvent(triggerBtn, null));
            });

            assertTrue(guardarEnVuelo.await(5, TimeUnit.SECONDS));
            liberarGuardar.countDown();
            JavaFxTestSupport.awaitCondition(() -> !triggerBtn.isDisabled(),
                    5L, "Debe rehabilitar botón tras completar guardarProducto");
            assertEquals(1, llamadasGuardarProd.get(), "Guarda anti-reentrancia debe evitar doble envío");
            assertTrue(guardarOffFx.get());

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                @SuppressWarnings("unchecked")
                TableView<Producto> tblProd = (TableView<Producto>) root.lookup("#tblProductos");
                tblProd.getSelectionModel().selectFirst();
                ctrl.handleAlternarDisponibilidad(new ActionEvent(triggerBtn, null));
            });
            JavaFxTestSupport.awaitCondition(() -> alternarOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "alternarDisponibilidad debe ejecutarse fuera de FXAT");

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                ((TextField) root.lookup("#txtInsCodigo")).setText("INS-99");
                ((TextField) root.lookup("#txtInsNombre")).setText("Limón");
                @SuppressWarnings("unchecked")
                ComboBox<String> cmbUm = (ComboBox<String>) root.lookup("#cmbInsUnidad");
                cmbUm.setValue("KG");
                ((TextField) root.lookup("#txtInsStockInicial")).setText("10");
                ((TextField) root.lookup("#txtInsStockMinimo")).setText("2");
                ((TextField) root.lookup("#txtInsCosto")).setText("6.50");
                ctrl.handleGuardarInsumo(new ActionEvent(triggerBtn, null));
            });
            JavaFxTestSupport.awaitCondition(() -> insumoOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "guardarInsumo debe ejecutarse fuera de FXAT");

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                @SuppressWarnings("unchecked")
                TableView<Insumo> tblIns = (TableView<Insumo>) root.lookup("#tblInsumos");
                tblIns.getSelectionModel().selectFirst();
                ((TextField) root.lookup("#txtNuevoStock")).setText("14.00");
                ctrl.handleAjustarStock(new ActionEvent(triggerBtn, null));
            });
            JavaFxTestSupport.awaitCondition(() -> ajusteOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "registrarAjusteStock debe ejecutarse fuera de FXAT");

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<Producto> cmbRecProd = (ComboBox<Producto>) root.lookup("#cmbRecetaPlato");
                @SuppressWarnings("unchecked")
                ComboBox<Insumo> cmbRecIns = (ComboBox<Insumo>) root.lookup("#cmbAgregarInsumo");
                cmbRecProd.getSelectionModel().select(prod);
                cmbRecIns.getSelectionModel().select(insumo);
                ((TextField) root.lookup("#txtCantidadReceta")).setText("0.500");
                ctrl.handleAsociarInsumoReceta(new ActionEvent(triggerBtn, null));
            });
            JavaFxTestSupport.awaitCondition(() -> recetaOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "asociarInsumoAReceta debe ejecutarse fuera de FXAT");

            JavaFxTestSupport.awaitCondition(() -> !((TableView<?>) root.lookup("#tblReceta")).getItems().isEmpty(),
                    5L, "Debe recargarse receta del plato");
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                @SuppressWarnings("unchecked")
                TableView<Receta> tblRec = (TableView<Receta>) root.lookup("#tblReceta");
                tblRec.getSelectionModel().selectFirst();
                ctrl.handleEliminarItemReceta(new ActionEvent(triggerBtn, null));
            });
            JavaFxTestSupport.awaitCondition(() -> eliminarRecetaOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "eliminarInsumoDeReceta debe ejecutarse fuera de FXAT");

            pingOffFx.set(false);
            JavaFxTestSupport.runOnFxThreadAndWait(() -> ctrl.handleTestPing(new ActionEvent(triggerBtn, null)));
            JavaFxTestSupport.awaitCondition(() -> pingOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "handleTestPing debe ejecutarse fuera de FXAT");

            JavaFxTestSupport.runOnFxThreadAndWait(() -> ctrl.handleRecargarPool(new ActionEvent(triggerBtn, null)));
            JavaFxTestSupport.awaitCondition(() -> recargarPoolOffFx.get() && !triggerBtn.isDisabled(),
                    5L, "handleRecargarPool debe ejecutarse fuera de FXAT");
        } finally {
            liberarGuardar.countDown();
        }
    }

    @Test
    void loginControllerAuditaTotpYConsultaOnboardingFueraDeFxat() throws Exception {
        AtomicBoolean auditOffFx = new AtomicBoolean(false);
        CountDownLatch auditCalled = new CountDownLatch(1);
        AtomicBoolean onboardingOffFx = new AtomicBoolean(false);
        CountDownLatch onboardingCalled = new CountDownLatch(1);

        Usuario admin2Fa = new Usuario(7, 7, 1, "admin", "hash", true);
        admin2Fa.setNombreRol("ADMIN");
        admin2Fa.setTotpHabilitado(true);
        admin2Fa.setTotpSecret("JBSWY3DPEHPK3PXP");

        AuthService stubAuth = (AuthService) Proxy.newProxyInstance(
                AuthService.class.getClassLoader(),
                new Class<?>[]{AuthService.class},
                (proxy, method, args) -> {
                    if ("establecerSesionActiva".equals(method.getName())) {
                        AuthService.setUsuarioSesionActual((Usuario) args[0]);
                        return null;
                    }
                    return null;
                });

        OnboardingService fakeOnboarding = new OnboardingService(
                (com.foodcore.dao.ConfiguracionRestauranteDAO) Proxy.newProxyInstance(
                        com.foodcore.dao.ConfiguracionRestauranteDAO.class.getClassLoader(),
                        new Class<?>[]{com.foodcore.dao.ConfiguracionRestauranteDAO.class},
                        (p, m, a) -> null),
                (com.foodcore.dao.CategoriaDAO) Proxy.newProxyInstance(
                        com.foodcore.dao.CategoriaDAO.class.getClassLoader(),
                        new Class<?>[]{com.foodcore.dao.CategoriaDAO.class},
                        (p, m, a) -> List.of()),
                (com.foodcore.dao.ProductoDAO) Proxy.newProxyInstance(
                        com.foodcore.dao.ProductoDAO.class.getClassLoader(),
                        new Class<?>[]{com.foodcore.dao.ProductoDAO.class},
                        (p, m, a) -> List.of()),
                (com.foodcore.dao.MesaDAO) Proxy.newProxyInstance(
                        com.foodcore.dao.MesaDAO.class.getClassLoader(),
                        new Class<?>[]{com.foodcore.dao.MesaDAO.class},
                        (p, m, a) -> null),
                () -> null) {
            @Override
            public boolean necesitaOnboarding() {
                onboardingOffFx.set(!Platform.isFxApplicationThread());
                onboardingCalled.countDown();
                return false;
            }
        };

        AuditoriaConsultaService fakeAuditoria = new AuditoriaConsultaService(null) {
            @Override
            public void registrarEventoBestEffort(int idUsuario, String accion, String entidadAfectada,
                                                  String datosAnteriores, String datosNuevos) {
                auditOffFx.set(!Platform.isFxApplicationThread());
                auditCalled.countDown();
            }
        };

        TotpService totp = new TotpService();
        AtomicReference<LoginController> ctrlRef = new AtomicReference<>();
        AtomicReference<Parent> rootRef = new AtomicReference<>();
        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/LoginView.fxml"));
                loader.setControllerFactory(type -> type == LoginController.class
                        ? new LoginController(stubAuth, fakeOnboarding, totp, fakeAuditoria)
                        : null);
                Parent root = loader.load();
                new Scene(root, 1080, 700);
                rootRef.set(root);
                ctrlRef.set(loader.getController());
                ctrlRef.get().procesarUsuarioAutenticado(admin2Fa);
                root.applyCss();
                root.layout();
                ((TextField) root.lookup("#txtTotpCodigo")).setText("000000");
                ctrlRef.get().handleVerificarTotp();
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });

        assertTrue(auditCalled.await(5, TimeUnit.SECONDS), "Debe auditar fallo 2FA asíncronamente");
        assertTrue(auditOffFx.get(), "registrarEventoBestEffort debe ejecutarse fuera de FXAT");

        Label lblTotpError = (Label) rootRef.get().lookup("#lblTotpError");
        assertTrue(lblTotpError.isVisible());

        Usuario adminOk = new Usuario(8, 8, 1, "adminok", "hash", true);
        adminOk.setNombreRol("ADMIN");
        adminOk.setTotpHabilitado(false);
        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            ((PasswordField) rootRef.get().lookup("#txtPassword")).setText("ok");
            ctrlRef.get().procesarUsuarioAutenticado(adminOk);
            ctrlRef.get().detenerRecursos();
        });

        assertTrue(onboardingCalled.await(5, TimeUnit.SECONDS), "Debe consultar onboarding en worker");
        assertTrue(onboardingOffFx.get(), "onboardingService.necesitaOnboarding debe ejecutarse fuera de FXAT");
        assertFalse(ctrlRef.get().isAuroraActiva());
    }
}
