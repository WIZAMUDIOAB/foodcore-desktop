package com.foodcore.offline;

import com.foodcore.exception.NegocioException;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.service.PedidoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de precisión monetaria ({@link SqliteMoneyCodec}),
 * transacciones SQLite ({@link SqliteTransactionTemplate}) y manejo de errores en {@link SyncWorker}
 * (F-FIN-002, F-ERR-032..034, F-CONC-001, F-CONC-025).
 */
class SyncWorkerPrecisionAndErrorTest {

    private static final String TEST_KEY = "FoodCore-PR02-Unit-Key#2026!";

    @TempDir
    Path tempDir;

    private String previousOfflineKey;

    @BeforeEach
    void setUp() {
        previousOfflineKey = System.getProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY);
        System.setProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY, TEST_KEY);
        LocalDatabaseManager.setDbPath(tempDir.resolve("pr02_unit.db").toString());
    }

    @AfterEach
    void tearDown() {
        LocalDatabaseManager.setDbPath(null);
        if (previousOfflineKey != null) {
            System.setProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY, previousOfflineKey);
        } else {
            System.clearProperty(OfflineCryptoService.ENV_OFFLINE_DB_KEY);
        }
    }

    @Test
    void sqliteMoneyCodecPreservaCentavosYRedondeoExacto() {
        assertEquals("0.00", SqliteMoneyCodec.encode(null));
        assertEquals("0.30", SqliteMoneyCodec.encode(new BigDecimal("0.10").add(new BigDecimal("0.20"))));
        assertEquals("19.99", SqliteMoneyCodec.encode(new BigDecimal("19.99")));
        assertEquals("20.00", SqliteMoneyCodec.encode(new BigDecimal("19.995")));
        assertEquals("12345.67", SqliteMoneyCodec.encode(new BigDecimal("12345.67")));
        assertEquals("9999999.99", SqliteMoneyCodec.encode(new BigDecimal("9999999.99")));

        assertEquals(new BigDecimal("0.30"), SqliteMoneyCodec.decode("0.30"));
        assertEquals(new BigDecimal("19.99"), SqliteMoneyCodec.decode("19.99"));
        assertEquals(new BigDecimal("12345.67"), SqliteMoneyCodec.decode("12345.67"));
        assertEquals(new BigDecimal("0.00"), SqliteMoneyCodec.decode((String) null));
    }

    @Test
    void sqliteTransactionTemplateReintentaBusyYHaceRollbackEnFallo() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        SqliteTransactionTemplate tpl = new SqliteTransactionTemplate(sleeps::add);
        AtomicInteger intentos = new AtomicInteger();

        String res = tpl.executeInTransaction(() -> crearFakeConn(false), conn -> {
            if (intentos.incrementAndGet() < 3) {
                throw new SQLException("database is locked", "HY000", 5);
            }
            return "OK";
        });
        assertEquals("OK", res);
        assertEquals(List.of(50L, 100L), sleeps);

        List<Long> sleepsAgotados = new ArrayList<>();
        SqliteTransactionTemplate tplAgotado = new SqliteTransactionTemplate(sleepsAgotados::add);
        assertThrows(SQLException.class, () -> tplAgotado.executeInTransaction(() -> crearFakeConn(false), conn -> {
            throw new SQLException("SQLITE_BUSY", "HY000", 5);
        }));
        assertEquals(List.of(50L, 100L), sleepsAgotados);

        AtomicInteger rollbacks = new AtomicInteger();
        assertThrows(SQLException.class, () -> tpl.executeInTransaction(() -> crearFakeConnConRollback(rollbacks), conn -> {
            throw new SQLException("Fallo en mitad", "42000", 1);
        }));
        assertEquals(1, rollbacks.get());
    }

    @Test
    void syncWorkerRechazaNegocioSinReintentarYNotificaErrorDeStorage() throws Exception {
        LocalDatabaseManager.inicializarEsquemaLocal();
        PedidoService failingService = crearPedidoServiceQueFallaCon(new NegocioException("Stock insuficiente"));
        SyncWorker worker = SyncWorker.crearParaPruebas(
                failingService,
                new SqliteOutboxRepository(),
                new SqliteTransactionTemplate(ms -> { }),
                LocalDatabaseManager::getLocalConnection,
                () -> crearFakeConn(false));

        Pedido p = new Pedido();
        p.setIdUsuario(2);
        p.setNumeroMesa("03");
        p.setTotal(new BigDecimal("19.99"));
        DetallePedido d = new DetallePedido(0, 0, 1, "Plato", 1, new BigDecimal("19.99"), new BigDecimal("19.99"), "");
        int idLocal = worker.guardarPedidoEnOutboxLocal(p, List.of(d));
        assertTrue(idLocal > 0);

        AtomicReference<String> ultimaAlerta = new AtomicReference<>();
        worker.addListener((online, pend, alerta) -> {
            if (alerta != null) {
                ultimaAlerta.set(alerta);
            }
        });

        int sincronizados = worker.procesarOutboxSync();
        assertEquals(0, sincronizados);
        assertEquals(0, worker.contarPedidosPendientes());
        assertTrue(ultimaAlerta.get() != null && ultimaAlerta.get().contains("Stock insuficiente"));

        try (Connection raw = DriverManager.getConnection("jdbc:sqlite:" + LocalDatabaseManager.getDbPath());
             PreparedStatement ps = raw.prepareStatement("SELECT estado, intentos FROM outbox_sync WHERE id_pedido_local = ?")) {
            ps.setInt(1, idLocal);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("RECHAZADO", rs.getString("estado"));
                assertEquals(1, rs.getInt("intentos"));
            }
        }

        SyncWorker brokenStorageWorker = SyncWorker.crearParaPruebas(
                failingService,
                new SqliteOutboxRepository(),
                new SqliteTransactionTemplate(ms -> { }),
                () -> {
                    throw new SQLException("SQLITE_CORRUPT simulado");
                },
                () -> {
                    throw new SQLException("MySQL caído simulado");
                });
        OptionalInt pendOpt = brokenStorageWorker.consultarPedidosPendientes();
        assertTrue(pendOpt.isEmpty(), "Error de almacenamiento SQLite no debe confundirse con 0 pendientes");
        assertFalse(brokenStorageWorker.verificarConectividadServidor());
    }

    private static Connection crearFakeConn(boolean closed) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> true;
                    case "isClosed" -> closed;
                    default -> null;
                });
    }

    private static Connection crearFakeConnConRollback(AtomicInteger rollbacks) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> true;
                    case "rollback" -> {
                        rollbacks.incrementAndGet();
                        yield null;
                    }
                    default -> null;
                });
    }

    private static PedidoService crearPedidoServiceQueFallaCon(Exception ex) {
        return (PedidoService) Proxy.newProxyInstance(
                PedidoService.class.getClassLoader(),
                new Class<?>[]{PedidoService.class},
                (proxy, method, args) -> {
                    if ("registrarPedidoYEnviarComanda".equals(method.getName())) {
                        throw ex;
                    }
                    return null;
                });
    }
}
