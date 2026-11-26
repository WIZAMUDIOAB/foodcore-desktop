package com.foodcore.controller;

import com.foodcore.exception.ConflictoEstadoException;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.Producto;
import com.foodcore.model.ProductoModificador;
import com.foodcore.model.ProductoVariante;
import com.foodcore.model.Usuario;
import com.foodcore.security.SesionManager;
import com.foodcore.security.SesionUsuario;
import com.foodcore.service.MozoOrdenService;
import com.foodcore.service.PedidoService;
import com.foodcore.service.PersonalizacionProductoService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica precarga y personalización fuera de FXAT, guarda contra doble envío y
 * estabilidad de {@code idempotencyKey} en {@link MozoOrderController} (PR-12 / F-CONC-009).
 */
class MozoOrderAsyncUnitTest {

    @BeforeAll
    static void iniciarFx() throws Exception {
        JavaFxTestSupport.iniciarToolkit();
    }

    @AfterEach
    void limpiarSesion() {
        SesionManager.cerrarSesion();
    }

    @Test
    @DisplayName("PR-12: cargarPedidoExistenteAsync opera fuera de FXAT y handleEnviarComanda bloquea doble clic con idempotencyKey estable")
    void cargaPedidoYEnvioComandaFueraDeFxatConDobleSubmitGuard() throws Exception {
        Usuario mozo = new Usuario();
        mozo.setIdUsuario(3);
        mozo.setUsername("mozo");
        SesionManager.setUsuarioActual(mozo);

        AtomicBoolean cargaDetallesEnFxat = new AtomicBoolean(true);
        AtomicBoolean envioEnFxat = new AtomicBoolean(true);
        AtomicBoolean resolverEnFxat = new AtomicBoolean(true);
        CountDownLatch primerEnvioEnCurso = new CountDownLatch(1);
        CountDownLatch liberarPrimerEnvio = new CountDownLatch(1);
        AtomicInteger llamadasEnvio = new AtomicInteger();
        List<String> keysEnviadas = new CopyOnWriteArrayList<>();

        PersonalizacionProductoService fakePersonalizacion = new PersonalizacionProductoService() {
            @Override
            public List<Producto> listarProductosDisponiblesConOpciones() {
                return List.of();
            }

            @Override
            public List<Producto> listarProductosDisponiblesConOpciones(Connection conn) {
                return List.of();
            }

            @Override
            public List<Producto> listarTodosConOpciones() {
                return List.of();
            }

            @Override
            public List<Producto> listarTodosConOpciones(Connection conn) {
                return List.of();
            }

            @Override
            public void enriquecerProductoConOpciones(Connection conn, Producto producto) {
            }

            @Override
            public Producto resolverOpcionesProducto(Producto producto) {
                resolverEnFxat.set(Platform.isFxApplicationThread());
                return producto;
            }

            @Override
            public List<ProductoVariante> listarVariantesPorProducto(int idProducto) {
                return List.of();
            }

            @Override
            public void guardarConfiguracionProducto(int idProducto, List<ProductoVariante> variantes,
                                                     List<Integer> idsModificadoresAsociados) {
            }

            @Override
            public List<ProductoModificador> listarModificadoresGlobales() {
                return List.of();
            }

            @Override
            public ProductoModificador guardarModificadorGlobal(String nombre, BigDecimal precio) {
                return null;
            }

            @Override
            public void eliminarModificadorGlobal(int idModificador) {
            }

            @Override
            public List<ProductoModificador> listarModificadoresPorProducto(int idProducto) {
                return List.of();
            }
        };

        MozoOrdenService fakeOrdenService = new MozoOrdenService() {
            @Override
            public List<Producto> listarProductosDisponiblesConOpciones() {
                return List.of();
            }
        };

        PedidoService fakePedidoService = new PedidoService() {
            @Override
            public Pedido crearPedido(Pedido pedido, List<DetallePedido> detalles) {
                return pedido;
            }

            @Override
            public Pedido registrarPedidoYEnviarComanda(Pedido pedido, List<DetallePedido> detalles)
                    throws SQLException {
                envioEnFxat.set(Platform.isFxApplicationThread());
                int intento = llamadasEnvio.incrementAndGet();
                keysEnviadas.add(pedido.getIdempotencyKey());
                if (intento == 1) {
                    primerEnvioEnCurso.countDown();
                    try {
                        liberarPrimerEnvio.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                    throw new SQLException("Error SQL de negocio no transitorio", "42000");
                }
                return pedido;
            }

            @Override
            public void actualizarEstadoMesaOptimista(long idMesa, String nuevoEstado, int versionEsperada)
                    throws ConflictoEstadoException {
            }

            @Override
            public Pedido adicionarItemsPostEntrega(int idPedido, List<DetallePedido> nuevosItems, SesionUsuario sesion)
                    throws NegocioException {
                return null;
            }

            @Override
            public BigDecimal calcularTotal(int idPedido) {
                return new BigDecimal("32.50");
            }

            @Override
            public List<DetallePedido> listarDetallesPorPedido(int idPedido) {
                cargaDetallesEnFxat.set(Platform.isFxApplicationThread());
                return List.of(new DetallePedido(1, idPedido, 10, "Ceviche Clásico", 1,
                        new BigDecimal("32.50"), new BigDecimal("32.50"), ""));
            }

            @Override
            public Pedido agregarItemsAPedido(int idPedido, List<DetallePedido> nuevosItems) {
                return new Pedido();
            }

            @Override
            public Pedido agregarItemsAPedido(int idPedido, List<DetallePedido> nuevosItems, SesionUsuario sesion) {
                return new Pedido();
            }

            @Override
            public boolean transferirMesa(int idMesaOrigen, int idMesaDestino) {
                return true;
            }

            @Override
            public List<DetallePedido> listarItemsPendientesCocina() {
                return List.of();
            }

            @Override
            public List<Pedido> listarPedidosPendientesCocina() {
                return List.of();
            }

            @Override
            public List<DetallePedido> listarItemsPendientesCocinaPorPedido(int idPedido) {
                return List.of();
            }

            @Override
            public void actualizarEstadoKds(int idDetallePedido, int idPedido, String estado) {
            }

            @Override
            public void marcarItemEnPreparacionKds(int idDetallePedido, int idPedido) {
            }

            @Override
            public void marcarItemEstadoYActualizarPedidoKds(int idDetallePedido, int idPedido, String nuevoEstadoDetalle) {
            }

            @Override
            public String obtenerEstadoCocinaDetalle(int idDetallePedido) {
                return "PENDIENTE";
            }

            @Override
            public void marcarPedidoEntregadoKds(List<Integer> idsDetalle, int idPedido) {
            }

            @Override
            public void reordenarPrioridadKds(List<Integer> idsDetalleOrdenDescendente) {
            }
        };

        AtomicReference<MozoOrderController> ctrlRef = new AtomicReference<>();
        try {
            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                try {
                    FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/MozoOrderView.fxml"));
                    loader.setControllerFactory(type ->
                            new MozoOrderController(fakePersonalizacion, fakeOrdenService, fakePedidoService));
                    Parent root = loader.load();
                    new Scene(root, 1060, 720);
                    ctrlRef.set(loader.getController());
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });

            MozoOrderController ctrl = ctrlRef.get();

            // 1. Verificar precarga asíncrona de pedido existente fuera de FXAT
            Pedido existente = new Pedido();
            existente.setIdPedido(88);
            existente.setNumeroMesa("05");
            JavaFxTestSupport.runOnFxThreadAndWait(() -> ctrl.cargarPedidoExistenteAsync(existente));

            JavaFxTestSupport.awaitCondition(
                    () -> ctrl.getItems().size() == 1
                            && "Total: S/ 32.50".equals(ctrl.getLblTotal().getText()),
                    5L,
                    "cargarPedidoExistenteAsync debe poblar ítems y total en FXAT");
            assertFalse(cargaDetallesEnFxat.get(), "listarDetallesPorPedido debe ejecutarse fuera de FXAT");

            // 2. Verificar agregarPlatoAsync y doble clic en handleEnviarComanda para nueva comanda
            Producto plato = new Producto(12, 1, "P-12", "Lomo Saltado", "",
                    new BigDecimal("28.00"), new BigDecimal("10.00"), true);
            ctrl.limpiarPedidoParaNuevaComandaPruebas();
            JavaFxTestSupport.runOnFxThreadAndWait(() -> ctrl.agregarPlatoAsync(plato));
            JavaFxTestSupport.awaitCondition(
                    () -> ctrl.getItems().size() == 1,
                    5L,
                    "agregarPlatoAsync debe resolver opciones fuera de FXAT y agregar plato");
            assertFalse(resolverEnFxat.get(), "resolverOpcionesProducto debe ejecutarse fuera de FXAT");

            JavaFxTestSupport.runOnFxThreadAndWait(() -> {
                ctrl.handleEnviarComanda(null);
                ctrl.handleEnviarComanda(null);
            });

            assertTrue(primerEnvioEnCurso.await(5, TimeUnit.SECONDS));
            assertEquals(1, llamadasEnvio.get(), "Doble clic al enviar comanda debe ignorarse");
            assertFalse(envioEnFxat.get(), "registrarPedidoYEnviarComanda debe ejecutarse fuera de FXAT");

            liberarPrimerEnvio.countDown();
            JavaFxTestSupport.awaitCondition(
                    () -> !ctrl.isEnvioComandaEnCurso(),
                    5L,
                    "Tras fallo debe liberarse la guarda para reintentar");

            // Reintento tras error: debe conservar idempotencyKey
            JavaFxTestSupport.runOnFxThreadAndWait(() -> ctrl.handleEnviarComanda(null));
            JavaFxTestSupport.awaitCondition(
                    () -> llamadasEnvio.get() == 2 && !ctrl.isEnvioComandaEnCurso(),
                    5L,
                    "Reintento debe completar envío");

            assertEquals(2, keysEnviadas.size());
            assertNotNull(keysEnviadas.get(0));
            assertEquals(keysEnviadas.get(0), keysEnviadas.get(1),
                    "Reintento de comanda debe preservar la misma idempotencyKey");
        } finally {
            liberarPrimerEnvio.countDown();
        }
    }
}
