package com.foodcore.offline;

import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.support.MySqlIntegrationTestSupport;
import com.foodcore.util.ConexionBD;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas de integración MySQL <-> SQLite para precisión monetaria exacta en {@code TEXT}
 * e idempotencia end-to-end en {@link SyncWorker} (F-FIN-002, F-CONC-001, F-CONC-025).
 */
class SyncWorkerIdempotencyIT {

    private static final String TEST_KEY = "FoodCore-PR02-IT-Key#2026!";

    @TempDir
    Path tempDir;

    private String previousOfflineKey;

    @BeforeEach
    void setUp() {
        MySqlIntegrationTestSupport.inicializarEntornoMySql();
        previousOfflineKey = System.getProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY);
        System.setProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY, TEST_KEY);
        LocalDatabaseManager.setDbPath(tempDir.resolve("pr02_it.db").toString());
    }

    @AfterEach
    void tearDown() {
        SyncWorker.getInstancia().setSimularDesconexionRed(false);
        LocalDatabaseManager.setDbPath(null);
        if (previousOfflineKey != null) {
            System.setProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY, previousOfflineKey);
        } else {
            System.clearProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY);
        }
    }

    @Test
    @DisplayName("PR-02 IT: Sincronización de catálogo preserva centavos TEXT y doble sync produce 1 solo pedido MySQL")
    void syncCatalogoYIdempotenciaDobleEnvioPreservanPrecision() throws Exception {
        try (Connection conn = ConexionBD.getConnection();
             PreparedStatement psCat = conn.prepareStatement(
                     "INSERT INTO categoria (id_categoria, nombre, descripcion) VALUES (99, 'Precisión', 'Test') "
                             + "ON DUPLICATE KEY UPDATE nombre = VALUES(nombre)");
             PreparedStatement psProd = conn.prepareStatement(
                     "INSERT INTO producto (id_producto, id_categoria, codigo, nombre, precio_venta, disponible, activo) "
                             + "VALUES (9901, 99, 'PREC-01', 'Plato Exacto', 12345.67, 1, 1) "
                             + "ON DUPLICATE KEY UPDATE precio_venta = VALUES(precio_venta)")) {
            psCat.executeUpdate();
            psProd.executeUpdate();
        }

        SyncWorker worker = SyncWorker.getInstancia();
        assertTrue(worker.sincronizarCatalogoHaciaLocal(), "Catálogo debe sincronizarse hacia SQLite");

        try (Connection sqliteConn = DriverManager.getConnection("jdbc:sqlite:" + LocalDatabaseManager.getDbPath());
             PreparedStatement ps = sqliteConn.prepareStatement(
                     "SELECT precio_venta FROM item_vendible WHERE id_producto = 9901");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertEquals("12345.67", rs.getString("precio_venta"));
            assertEquals(new BigDecimal("12345.67"), SqliteMoneyCodec.decode(rs, "precio_venta"));
        }

        String idemKey = UUID.randomUUID().toString();
        Pedido p = new Pedido(0, 2, 1, "01", "REGISTRADO", new BigDecimal("12345.97"));
        p.setCostoEnvio(new BigDecimal("0.30"));
        p.setIdempotencyKey(idemKey);
        DetallePedido det = new DetallePedido(0, 0, 9901, "Plato Exacto", 1,
                new BigDecimal("12345.67"), new BigDecimal("12345.67"), "");

        worker.setSimularDesconexionRed(true);
        worker.guardarPedidoEnOutboxLocal(p, List.of(det));

        worker.setSimularDesconexionRed(false);
        assertEquals(1, worker.procesarOutboxSync());

        // Simular fallo entre COMMIT remoto y purga SQLite re-encolando la misma idempotencyKey
        worker.guardarPedidoEnOutboxLocal(p, List.of(det));
        assertEquals(1, worker.procesarOutboxSync());
        assertEquals(0, worker.contarPedidosPendientes());

        try (Connection conn = ConexionBD.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) AS cnt, MAX(total) AS total_val FROM pedido WHERE idempotency_key = ?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt("cnt"), "La doble sincronización debe crear exactamente 1 pedido");
                assertEquals(new BigDecimal("12345.97"), rs.getBigDecimal("total_val"));
            }
        }
    }
}
