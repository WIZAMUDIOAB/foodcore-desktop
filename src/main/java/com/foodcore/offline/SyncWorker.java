package com.foodcore.offline;

import com.foodcore.exception.CodigoError;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.dto.OfflineOrderPayloadDTO;
import com.foodcore.service.PedidoService;
import com.foodcore.service.impl.PedidoServiceImpl;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.JsonMapperProvider;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Worker en segundo plano para el Modo Offline y Sincronización Outbox (§1.1, §1.2).
 * Gestiona el caché local transaccional de productos/mesas, encolado cifrado en SQLite,
 * límite Dead Letter ({@link #MAX_INTENTOS_OUTBOX}) y notificación segura de estado ONLINE/OFFLINE.
 */
public class SyncWorker {

    public static final int MAX_INTENTOS_OUTBOX = 5;

    private static final Logger LOGGER = Logger.getLogger(SyncWorker.class.getName());
    private static final int LIMITE_LOTE_OUTBOX = 20;
    private static final SyncWorker INSTANCIA = new SyncWorker();

    @FunctionalInterface
    interface RemotePedidoSender {
        void enviar(Pedido pedido, List<DetallePedido> detalles) throws Exception;
    }

    private final AtomicBoolean redDisponible = new AtomicBoolean(true);
    private final AtomicBoolean simularDesconexion = new AtomicBoolean(false);
    private final AtomicBoolean syncEnProgreso = new AtomicBoolean(false);
    private final AtomicBoolean ultimoEstadoConectividad = new AtomicBoolean(true);

    private final RemotePedidoSender remotePedidoSender;
    private final SqliteOutboxRepository outboxRepository;
    private final SqliteTransactionTemplate txTemplate;
    private final SqliteTransactionTemplate.ConnectionSupplier localConnectionSupplier;
    private final SqliteTransactionTemplate.ConnectionSupplier remoteConnectionSupplier;

    private ScheduledExecutorService scheduler;
    private String esquemaInicializadoRuta;
    private final CopyOnWriteArrayList<SyncStatusListener> listeners = new CopyOnWriteArrayList<>();

    public interface SyncStatusListener {
        void onStatusChanged(boolean online, int pedidosPendientes, String mensajeAlerta);
    }

    public static SyncWorker getInstancia() {
        return INSTANCIA;
    }

    private SyncWorker() {
        this(new PedidoServiceImpl()::registrarPedidoYEnviarComanda,
                new SqliteOutboxRepository(),
                new SqliteTransactionTemplate(),
                LocalDatabaseManager::getLocalConnection,
                ConexionBD::getConnection);
    }

    static SyncWorker crearParaPruebas(PedidoService pedidoService,
                                       SqliteOutboxRepository outboxRepository,
                                       SqliteTransactionTemplate txTemplate,
                                       SqliteTransactionTemplate.ConnectionSupplier localConnectionSupplier,
                                       SqliteTransactionTemplate.ConnectionSupplier remoteConnectionSupplier) {
        return new SyncWorker(
                Objects.requireNonNull(pedidoService, "pedidoService")::registrarPedidoYEnviarComanda,
                outboxRepository, txTemplate, localConnectionSupplier, remoteConnectionSupplier);
    }

    private SyncWorker(RemotePedidoSender remotePedidoSender,
                       SqliteOutboxRepository outboxRepository,
                       SqliteTransactionTemplate txTemplate,
                       SqliteTransactionTemplate.ConnectionSupplier localConnectionSupplier,
                       SqliteTransactionTemplate.ConnectionSupplier remoteConnectionSupplier) {
        this.remotePedidoSender = Objects.requireNonNull(remotePedidoSender, "remotePedidoSender");
        this.outboxRepository = Objects.requireNonNull(outboxRepository, "outboxRepository");
        this.txTemplate = Objects.requireNonNull(txTemplate, "txTemplate");
        this.localConnectionSupplier = Objects.requireNonNull(localConnectionSupplier, "localConnectionSupplier");
        this.remoteConnectionSupplier = Objects.requireNonNull(remoteConnectionSupplier, "remoteConnectionSupplier");
    }

    private synchronized void asegurarEsquemaInicializado() throws SQLException {
        OfflineCryptoService.requireKey();
        String rutaActual = LocalDatabaseManager.getDbPath();
        Path dbFile = Path.of(rutaActual).toAbsolutePath().normalize();
        boolean archivoInexistenteOVacio;
        try {
            archivoInexistenteOVacio = Files.notExists(dbFile) || Files.size(dbFile) == 0;
        } catch (IOException ex) {
            throw new SQLException("No se pudo verificar estado de la base de datos SQLite local.", ex);
        }
        if (!rutaActual.equals(esquemaInicializadoRuta) || archivoInexistenteOVacio) {
            LocalDatabaseManager.inicializarEsquemaLocal();
            esquemaInicializadoRuta = rutaActual;
        }
    }

    public void addListener(SyncStatusListener listener) {
        if (listener != null && listeners.addIfAbsent(listener)) {
            notificarListeners(null);
        }
    }

    public void removeListener(SyncStatusListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public int getCantidadListeners() {
        return listeners.size();
    }

    public boolean isOnline() {
        return redDisponible.get() && !simularDesconexion.get();
    }

    public boolean isSimularDesconexionRed() {
        return simularDesconexion.get();
    }

    public void setSimularDesconexionRed(boolean sinRed) {
        if (sinRed) {
            OfflineCryptoService.requireKey();
            try {
                asegurarEsquemaInicializado();
            } catch (SQLException ex) {
                throw new IllegalStateException("No se pudo inicializar almacenamiento SQLite local cifrado.", ex);
            }
        }
        this.simularDesconexion.set(sinRed);
        this.redDisponible.set(!sinRed);
        notificarListeners(sinRed ? "Modo Offline activado: Sin conexión con el servidor central." : "Red reestablecida.");
    }

    /**
     * Sincroniza el catálogo de productos y mesas hacia la BD local en una única transacción SQLite,
     * desactivando previamente los ítems o mesas que fueron retirados en el servidor central (§1.1).
     */
    public synchronized boolean sincronizarCatalogoHaciaLocal() {
        OfflineCryptoService.requireKey();
        if (!verificarConectividadServidor()) {
            redDisponible.set(false);
            notificarListeners("Sin conexión: Operando con catálogo local en caché.");
            return false;
        }

        try {
            asegurarEsquemaInicializado();
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Error al preparar esquema SQLite local cifrado", e);
            notificarListeners("Error al preparar almacenamiento local offline.");
            return false;
        }

        try (Connection remoteConn = remoteConnectionSupplier.getConnection()) {
            txTemplate.executeInTransaction(localConnectionSupplier, localConn -> {
                outboxRepository.sincronizarCatalogoLocal(remoteConn, localConn);
                return null;
            });
            redDisponible.set(true);
            notificarListeners(null);
            return true;
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Error al sincronizar catálogo remoto hacia BD local", e);
            redDisponible.set(false);
            notificarListeners("Error al sincronizar catálogo con servidor central.");
            return false;
        }
    }

    /**
     * Guarda el pedido localmente en SQLite con campos sensibles cifrados y lo encola en outbox_sync (§1.2).
     */
    public synchronized int guardarPedidoEnOutboxLocal(Pedido pedido, List<DetallePedido> detalles) throws SQLException {
        String cryptoKey = OfflineCryptoService.requireKey();
        asegurarEsquemaInicializado();

        int idPedidoLocal = txTemplate.executeInTransaction(localConnectionSupplier,
                conn -> outboxRepository.guardarPedidoYOutbox(conn, pedido, detalles, cryptoKey));
        notificarListeners(null);
        return idPedidoLocal;
    }

    /**
     * Procesa los registros pendientes de outbox_sync descifrando sus payloads e intentando enviarlos al servidor (§1.2).
     * Protegido contra ejecución concurrente mediante {@code syncEnProgreso} e idempotencia por {@code idempotencyKey}.
     */
    public synchronized int procesarOutboxSync() {
        if (!syncEnProgreso.compareAndSet(false, true)) {
            return 0;
        }
        try {
            String cryptoKey = OfflineCryptoService.requireKey();
            if (!verificarConectividadServidor()) {
                redDisponible.set(false);
                notificarListeners(null);
                return 0;
            }

            redDisponible.set(true);
            try {
                asegurarEsquemaInicializado();
            } catch (SQLException e) {
                LOGGER.log(Level.SEVERE, "Fallo al preparar esquema SQLite local cifrado", e);
                notificarListeners("Error crítico inicializando almacenamiento offline local.");
                return 0;
            }

            int exitosos = 0;
            try (Connection conn = localConnectionSupplier.getConnection()) {
                txTemplate.executeOnConnection(conn, c -> outboxRepository.purgarRegistrosSincronizados(c));
                List<SqliteOutboxRepository.OutboxItem> pendientes =
                        outboxRepository.listarPendientes(conn, LIMITE_LOTE_OUTBOX);

                for (SqliteOutboxRepository.OutboxItem item : pendientes) {
                    try {
                        String jsonPlano = OfflineCryptoService.decrypt(cryptoKey, item.payloadJson());
                        OfflineOrderPayloadDTO obj = JsonMapperProvider.getMapper()
                                .readValue(jsonPlano, OfflineOrderPayloadDTO.class);
                        Pedido pedido = obj.getPedido();
                        if (pedido != null && (pedido.getIdempotencyKey() == null || pedido.getIdempotencyKey().isBlank())) {
                            pedido.setIdempotencyKey(item.idempotencyKey());
                        }
                        List<DetallePedido> detalles = obj.getDetalles();

                        remotePedidoSender.enviar(pedido, detalles);

                        txTemplate.executeOnConnection(conn, c -> {
                            outboxRepository.eliminarRegistroSincronizado(c, item.idOutbox(), item.idPedidoLocal());
                            return null;
                        });
                        exitosos++;
                    } catch (Exception ex) {
                        LOGGER.log(Level.WARNING, "Error al sincronizar item outbox #" + item.idOutbox(), ex);
                        String errorMsg = ex.getMessage() != null ? ex.getMessage() : "Error desconocido";
                        String lowerErr = errorMsg.toLowerCase(Locale.ROOT);
                        boolean esConflictoMesa = lowerErr.contains("ya está ocupada") || lowerErr.contains("mesa ocupada");
                        boolean esErrorNegocio = ex instanceof NegocioException ne
                                && ne.getCodigoError() != CodigoError.ERROR_TRANSACCIONAL;
                        int nuevosIntentos = item.intentos() + 1;
                        boolean esDeadLetter = nuevosIntentos >= MAX_INTENTOS_OUTBOX;
                        boolean rechazarDefinitivo = esConflictoMesa || esErrorNegocio || esDeadLetter;
                        String nuevoEstado = rechazarDefinitivo ? "RECHAZADO" : "PENDIENTE";

                        txTemplate.executeOnConnection(conn, c -> {
                            outboxRepository.marcarErrorORechazado(
                                    c, item.idOutbox(), item.idPedidoLocal(),
                                    nuevoEstado, nuevosIntentos, errorMsg, rechazarDefinitivo);
                            return null;
                        });

                        if (rechazarDefinitivo) {
                            String alertaMsg = (esConflictoMesa || esErrorNegocio)
                                    ? "¡Conflicto! El pedido fue rechazado por el servidor: " + errorMsg
                                    : "Pedido offline #" + item.idOutbox() + " marcado como RECHAZADO tras "
                                            + nuevosIntentos + " intentos: " + errorMsg;
                            notificarListeners(alertaMsg);
                        }
                    }
                }
            } catch (SQLException | RuntimeException e) {
                LOGGER.log(Level.SEVERE, "Fallo al procesar cola outbox local", e);
                notificarListeners("Error leyendo o actualizando cola offline local: " + e.getMessage());
            }

            notificarListeners(null);
            return exitosos;
        } finally {
            syncEnProgreso.set(false);
        }
    }

    /**
     * Consulta explícitamente la cantidad de pedidos pendientes en SQLite local diferenciando error de almacenamiento.
     */
    public synchronized OptionalInt consultarPedidosPendientes() {
        if (!OfflineCryptoService.isKeyConfigured() && redDisponible.get()) {
            return OptionalInt.of(0);
        }
        try {
            asegurarEsquemaInicializado();
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Fallo preparando esquema SQLite al contar pedidos pendientes", e);
            return OptionalInt.empty();
        }
        try (Connection conn = localConnectionSupplier.getConnection()) {
            return OptionalInt.of(outboxRepository.contarPendientes(conn));
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.SEVERE, "Fallo consultando pedidos pendientes en outbox SQLite", e);
            return OptionalInt.empty();
        }
    }

    public synchronized int contarPedidosPendientes() {
        return consultarPedidosPendientes().orElse(0);
    }

    /**
     * Purga filas marcadas como {@code SINCRONIZADO} y pedidos huérfanos ya sincronizados.
     */
    public synchronized int purgarRegistrosSincronizados() throws SQLException {
        OfflineCryptoService.requireKey();
        asegurarEsquemaInicializado();
        return txTemplate.executeInTransaction(localConnectionSupplier, outboxRepository::purgarRegistrosSincronizados);
    }

    public static void rollbackSinOcultar(Connection conn, Throwable causaOriginal) {
        SqliteTransactionTemplate.rollbackSinOcultar(conn, causaOriginal);
    }

    public synchronized void iniciarServicioSyncPeriodico() {
        if (scheduler == null || scheduler.isShutdown()) {
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "SyncWorker-Daemon");
                t.setDaemon(true);
                return t;
            });
            scheduler.scheduleWithFixedDelay(() -> {
                try {
                    procesarOutboxSync();
                } catch (Throwable t) {
                    LOGGER.log(Level.WARNING, "Error en ciclo periódico de sincronización", t);
                }
            }, 5, 10, TimeUnit.SECONDS);
            LOGGER.info("SyncWorker iniciado cada 10s.");
        }
    }

    public synchronized void detenerServicioSyncPeriodico() {
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    public boolean verificarConectividadServidor() {
        if (simularDesconexion.get()) {
            ultimoEstadoConectividad.set(false);
            return false;
        }
        try (Connection conn = remoteConnectionSupplier.getConnection()) {
            boolean ok = conn != null && !conn.isClosed();
            if (ok) {
                ultimoEstadoConectividad.set(true);
            } else if (ultimoEstadoConectividad.compareAndSet(true, false)) {
                LOGGER.warning("Conexión MySQL retornó nula o cerrada durante chequeo de conectividad.");
            }
            return ok;
        } catch (SQLException | RuntimeException e) {
            if (ultimoEstadoConectividad.compareAndSet(true, false)) {
                LOGGER.log(Level.WARNING, "Conectividad MySQL perdida en SyncWorker: " + e.getMessage(), e);
            } else {
                LOGGER.log(Level.FINE, "Servidor MySQL continúa inaccesible: " + e.getMessage());
            }
            return false;
        }
    }

    private void notificarListeners(String alerta) {
        OptionalInt pendientesOpt = consultarPedidosPendientes();
        int pendientes = pendientesOpt.orElse(-1);
        String alertaFinal = alerta;
        if (pendientesOpt.isEmpty() && alertaFinal == null) {
            alertaFinal = "Error accediendo al almacenamiento offline local SQLite.";
        }
        boolean online = isOnline();
        for (SyncStatusListener l : listeners) {
            try {
                l.onStatusChanged(online, Math.max(0, pendientes), alertaFinal);
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "Error notificando listener de SyncWorker", ex);
            }
        }
    }
}
