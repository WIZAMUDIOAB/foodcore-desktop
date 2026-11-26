package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.impl.InsumoDAOImpl;
import com.foodcore.model.Insumo;
import com.foodcore.support.MySqlIntegrationTestSupport;
import com.foodcore.util.ConexionBD;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prueba de integración ACID y concurrencia pesimista ({@code FOR UPDATE}) para
 * {@link AnalisisMermasService} centralizado en {@link com.foodcore.tx.TransactionManager} (PR-07 / F-CONC-002).
 */
class AnalisisMermasConcurrencyIT {

    @BeforeEach
    void setUp() {
        MySqlIntegrationTestSupport.inicializarEntornoMySql();
    }

    @Test
    @DisplayName("PR-07 IT: Dos hilos concurrentes registrando merma respetan stock con bloqueo FOR UPDATE sin sobre-descuento")
    void concurrenciaMermasRespetaLockYRollback() throws Exception {
        InsumoDAO insumoDAO = new InsumoDAOImpl();
        String sku = "MERMA-IT-" + UUID.randomUUID().toString().substring(0, 6);
        long idInsumo;
        try (Connection conn = ConexionBD.getConnection()) {
            Insumo nuevo = new Insumo(
                    0L, sku, "Insumo Concurrencia Merma", "KG",
                    new BigDecimal("10.0000"), new BigDecimal("1.0000"), new BigDecimal("12.50"));
            idInsumo = insumoDAO.crear(conn, nuevo);
            assertTrue(idInsumo > 0);
        }

        try {
            AnalisisMermasService mermasService = new AnalisisMermasService();
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger exitosos = new AtomicInteger();
            AtomicInteger fallidos = new AtomicInteger();

            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    final int idx = i;
                    Callable<Void> task = () -> {
                        ready.countDown();
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                        try {
                            int idMerma = mermasService.registrarMerma(
                                    idInsumo, 1, new BigDecimal("6.0000"), "Caducado", "Hilo-" + idx);
                            assertTrue(idMerma > 0);
                            exitosos.incrementAndGet();
                        } catch (Exception ex) {
                            fallidos.incrementAndGet();
                        }
                        return null;
                    };
                    futures.add(pool.submit(task));
                }
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                start.countDown();
                for (Future<?> f : futures) {
                    f.get(15, TimeUnit.SECONDS);
                }
            }

            assertEquals(1, exitosos.get(), "Solo 1 merma de 6.0000 debe prosperar sobre stock inicial 10.0000");
            assertEquals(1, fallidos.get(), "La segunda merma concurrente debe revertirse por stock insuficiente");

            try (Connection conn = ConexionBD.getConnection()) {
                Insumo actualizado = insumoDAO.obtenerPorId(conn, idInsumo);
                assertNotNull(actualizado);
                assertEquals(0, new BigDecimal("4.0000").compareTo(actualizado.getStockActualDisponible()),
                        "El stock remanente debe ser exactamente 4.0000 sin pérdida de actualización");

                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM merma WHERE id_insumo = ?")) {
                    ps.setLong(1, idInsumo);
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals(1, rs.getInt(1), "Rollback debe eliminar registro de merma fallido");
                    }
                }
            }
        } finally {
            try (Connection conn = ConexionBD.getConnection();
                 PreparedStatement psK = conn.prepareStatement("DELETE FROM kardex_movimiento WHERE id_insumo = ?");
                 PreparedStatement psM = conn.prepareStatement("DELETE FROM merma WHERE id_insumo = ?");
                 PreparedStatement psMov = conn.prepareStatement("DELETE FROM movimiento_inventario WHERE id_insumo = ?");
                 PreparedStatement psIns = conn.prepareStatement("DELETE FROM insumo WHERE id_insumo = ?")) {
                psK.setLong(1, idInsumo);
                psK.executeUpdate();
                psM.setLong(1, idInsumo);
                psM.executeUpdate();
                psMov.setLong(1, idInsumo);
                psMov.executeUpdate();
                psIns.setLong(1, idInsumo);
                psIns.executeUpdate();
            }
        }
    }
}
