package com.foodcore.service;

import com.foodcore.dao.impl.CajaDAOImpl;
import com.foodcore.dao.impl.InsumoDAOImpl;
import com.foodcore.dao.impl.PedidoDAOImpl;
import com.foodcore.dao.impl.VentaDAOImpl;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Insumo;
import com.foodcore.model.Venta;
import com.foodcore.model.enums.Permiso;
import com.foodcore.security.AutorizacionService;
import com.foodcore.security.SesionUsuario;
import com.foodcore.service.impl.CajaServiceImpl;
import com.foodcore.service.impl.VentaServiceImpl;
import com.foodcore.support.MySqlIntegrationTestSupport;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.util.ConexionBD;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prueba de integración ACID y contención concurrente Venta + Anulación simultánea (§10.6 GAP / PR-47):
 * valida orden determinístico de locks pesimistas sobre múltiples insumos e invariante de saldo kardex.
 */
class VentaAnulacionConcurrencyIT {

    private VentaServiceImpl ventaService;
    private CajaServiceImpl cajaService;
    private InsumoDAOImpl insumoDAO;

    @BeforeEach
    void setUp() {
        MySqlIntegrationTestSupport.inicializarEntornoMySql();
        JdbcTransactionManager tx = new JdbcTransactionManager();
        insumoDAO = new InsumoDAOImpl();
        CajaDAOImpl cajaDAO = new CajaDAOImpl();
        ventaService = new VentaServiceImpl(tx, new VentaDAOImpl(), cajaDAO, insumoDAO, new PedidoDAOImpl());
        cajaService = new CajaServiceImpl(tx, cajaDAO);
    }

    @Test
    @DisplayName("PR-47 (§10.6): Venta y anulación simultáneas sobre múltiples insumos mantienen orden de lock e invariante kardex")
    void ventaYAnulacionSimultaneasConservanInvarianteStockYKardex() throws Exception {
        cajaService.abrirTurnoCaja(1, "Caja Venta+Anulacion", new BigDecimal("100.00"));

        long idInsumoA;
        long idInsumoB;
        int idProducto;
        try (Connection conn = ConexionBD.getConnection()) {
            idInsumoA = insumoDAO.crear(conn, new Insumo(
                    0L, "Pan Brioche Lock A", "UNIDAD",
                    new BigDecimal("5.0000"), new BigDecimal("1.0000"), new BigDecimal("2.50")));
            idInsumoB = insumoDAO.crear(conn, new Insumo(
                    0L, "Carne Angus Lock B", "UNIDAD",
                    new BigDecimal("5.0000"), new BigDecimal("1.0000"), new BigDecimal("10.00")));

            int idCat;
            try (PreparedStatement psCat = conn.prepareStatement(
                    "INSERT INTO categoria (nombre, descripcion) VALUES ('Hamburguesas', 'Linea Lock')",
                    Statement.RETURN_GENERATED_KEYS)) {
                psCat.executeUpdate();
                try (ResultSet rs = psCat.getGeneratedKeys()) {
                    assertTrue(rs.next());
                    idCat = rs.getInt(1);
                }
            }
            try (PreparedStatement psProd = conn.prepareStatement(
                    "INSERT INTO producto (id_categoria, nombre, precio_venta, stock_disponible) "
                            + "VALUES (?, 'Burger Lock Test', 32.00, 20)",
                    Statement.RETURN_GENERATED_KEYS)) {
                psProd.setInt(1, idCat);
                psProd.executeUpdate();
                try (ResultSet rsP = psProd.getGeneratedKeys()) {
                    assertTrue(rsP.next());
                    idProducto = rsP.getInt(1);
                }
            }
            try (PreparedStatement psRec = conn.prepareStatement(
                    "INSERT INTO receta (id_producto, id_insumo, cantidad_necesaria) VALUES (?, ?, 1.0000)")) {
                psRec.setInt(1, idProducto);
                psRec.setLong(2, idInsumoA);
                psRec.addBatch();
                psRec.setInt(1, idProducto);
                psRec.setLong(2, idInsumoB);
                psRec.addBatch();
                psRec.executeBatch();
            }
        }

        Venta v1 = crearVentaContado("50.00", "18.00");
        DetalleVenta dv1 = new DetalleVenta(0, 0, idProducto, "Burger Lock Test", 1,
                new BigDecimal("32.00"), new BigDecimal("32.00"));
        Venta ventaInicial = ventaService.procesarCobroVenta(v1, List.of(dv1), null);
        assertTrue(ventaInicial.getIdVenta() > 0);

        SesionUsuario sesionAdmin = new SesionUsuario(
                1L, "Administrador Sistema", "ADMIN",
                EnumSet.allOf(Permiso.class), "POS-CONC-01", LocalDateTime.of(2026, 11, 18, 10, 0));
        assertNotNull(new AutorizacionService());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> errorHiloVenta = new AtomicReference<>();
        AtomicReference<Throwable> errorHiloAnulacion = new AtomicReference<>();
        AtomicReference<Venta> segundaVentaRef = new AtomicReference<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> fVenta = pool.submit(() -> {
                ready.countDown();
                try {
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    Venta v2 = crearVentaContado("40.00", "8.00");
                    DetalleVenta dv2 = new DetalleVenta(0, 0, idProducto, "Burger Lock Test", 1,
                            new BigDecimal("32.00"), new BigDecimal("32.00"));
                    segundaVentaRef.set(ventaService.procesarCobroVenta(v2, List.of(dv2), null));
                } catch (Throwable t) {
                    errorHiloVenta.set(t);
                }
            });

            Future<?> fAnulacion = pool.submit(() -> {
                ready.countDown();
                try {
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    ventaService.anularVenta(
                            ventaInicial.getIdVenta(), false, sesionAdmin, "Anulacion concurrente IT");
                } catch (Throwable t) {
                    errorHiloAnulacion.set(t);
                }
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            fVenta.get(20, TimeUnit.SECONDS);
            fAnulacion.get(20, TimeUnit.SECONDS);
        }

        assertNull(errorHiloVenta.get(), () -> "Error en hilo de venta: " + errorHiloVenta.get());
        assertNull(errorHiloAnulacion.get(), () -> "Error en hilo de anulación: " + errorHiloAnulacion.get());
        assertNotNull(segundaVentaRef.get());

        try (Connection conn = ConexionBD.getConnection()) {
            assertEquals("ANULADA", consultarEstadoVenta(conn, ventaInicial.getIdVenta()));
            assertEquals("COMPLETADA", consultarEstadoVenta(conn, segundaVentaRef.get().getIdVenta()));

            BigDecimal stockEsperado = new BigDecimal("4.0000");
            for (long idInsumo : List.of(idInsumoA, idInsumoB)) {
                Insumo insumoFinal = insumoDAO.obtenerPorId(conn, idInsumo);
                assertNotNull(insumoFinal);
                assertEquals(0, stockEsperado.compareTo(insumoFinal.getStockActualDisponible()),
                        "Stock final esperado 4.0000 para insumo " + idInsumo);

                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT saldo_posterior FROM kardex_movimiento WHERE id_insumo = ? ORDER BY id_kardex DESC LIMIT 1")) {
                    ps.setLong(1, idInsumo);
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next(), "Debe existir movimiento kardex para insumo " + idInsumo);
                        assertEquals(0, insumoFinal.getStockActualDisponible().compareTo(rs.getBigDecimal(1)),
                                "Invariante kardex_movimiento.saldo_posterior == insumo.stock_actual_disponible");
                    }
                }
            }
        }
    }

    private static Venta crearVentaContado(String montoRecibido, String vuelto) {
        Venta v = new Venta();
        v.setIdUsuario(1);
        v.setMetodoPago("EFECTIVO");
        v.setMontoRecibido(new BigDecimal(montoRecibido));
        v.setVuelto(new BigDecimal(vuelto));
        v.setIdempotencyKey(UUID.randomUUID().toString());
        return v;
    }

    private static String consultarEstadoVenta(Connection conn, int idVenta) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("SELECT estado FROM venta WHERE id_venta = ?")) {
            ps.setInt(1, idVenta);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "Venta no encontrada #" + idVenta);
                return rs.getString(1);
            }
        }
    }
}
