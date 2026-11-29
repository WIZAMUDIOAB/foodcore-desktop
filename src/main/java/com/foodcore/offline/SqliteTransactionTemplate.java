package com.foodcore.offline;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Gestor transaccional centralizado para SQLite offline con rollback sin supresión de causa raíz,
 * restauración segura de {@code autoCommit} y reintento acotado ante {@code SQLITE_BUSY}/{@code SQLITE_LOCKED}.
 */
final class SqliteTransactionTemplate {

    static final int MAX_RETRIES = 3;
    static final long BASE_BACKOFF_MS = 50L;

    private static final Logger LOGGER = Logger.getLogger(SqliteTransactionTemplate.class.getName());

    @FunctionalInterface
    interface ConnectionSupplier {
        Connection getConnection() throws SQLException;
    }

    @FunctionalInterface
    interface SqliteWork<T> {
        T apply(Connection conn) throws SQLException;
    }

    private final LongConsumer backoffSleeper;

    SqliteTransactionTemplate() {
        this(SqliteTransactionTemplate::dormirBackoffPorDefecto);
    }

    SqliteTransactionTemplate(LongConsumer backoffSleeper) {
        this.backoffSleeper = Objects.requireNonNull(backoffSleeper, "backoffSleeper no puede ser nulo");
    }

    <T> T executeInTransaction(ConnectionSupplier supplier, SqliteWork<T> work) throws SQLException {
        Objects.requireNonNull(supplier, "supplier no puede ser nulo");
        Objects.requireNonNull(work, "work no puede ser nulo");

        for (int intento = 1; intento <= MAX_RETRIES; intento++) {
            try (Connection conn = supplier.getConnection()) {
                return executeOnConnection(conn, work);
            } catch (SQLException se) {
                if (!esSqliteBusyOLocked(se) || intento == MAX_RETRIES) {
                    throw se;
                }
                long esperaMs = BASE_BACKOFF_MS * (1L << (intento - 1));
                LOGGER.log(Level.WARNING,
                        "SQLite ocupado/bloqueado (errorCode={0}, intento={1}/{2}). Reintentando en {3} ms...",
                        new Object[]{se.getErrorCode(), intento, MAX_RETRIES, esperaMs});
                backoffSleeper.accept(esperaMs);
            }
        }
        throw new SQLException("Se agotaron los reintentos transaccionales en SQLite.");
    }

    <T> T executeOnConnection(Connection conn, SqliteWork<T> work) throws SQLException {
        Objects.requireNonNull(conn, "conn no puede ser nulo");
        Objects.requireNonNull(work, "work no puede ser nulo");

        boolean prevAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            T result = work.apply(conn);
            conn.commit();
            return result;
        } catch (SQLException | RuntimeException ex) {
            rollbackSinOcultar(conn, ex);
            throw ex;
        } finally {
            restaurarAutoCommitSeguro(conn, prevAutoCommit);
        }
    }

    static boolean esSqliteBusyOLocked(SQLException e) {
        if (e == null) {
            return false;
        }
        int code = e.getErrorCode();
        if (code == 5 || code == 6) {
            return true;
        }
        String msg = e.getMessage() != null ? e.getMessage().toLowerCase(Locale.ROOT) : "";
        return msg.contains("sqlite_busy") || msg.contains("database is locked") || msg.contains("sqlite_locked");
    }

    static void rollbackSinOcultar(Connection conn, Throwable causaOriginal) {
        if (conn == null) {
            return;
        }
        try {
            conn.rollback();
        } catch (SQLException rollbackEx) {
            if (causaOriginal != null) {
                causaOriginal.addSuppressed(rollbackEx);
            }
            LOGGER.log(Level.WARNING, "Fallo secundario al ejecutar rollback en SQLite local", rollbackEx);
        }
    }

    private static void restaurarAutoCommitSeguro(Connection conn, boolean prevAutoCommit) {
        if (conn == null) {
            return;
        }
        try {
            conn.setAutoCommit(prevAutoCommit);
        } catch (SQLException ex) {
            LOGGER.log(Level.WARNING, "No se pudo restaurar autoCommit en SQLite local", ex);
        }
    }

    private static void dormirBackoffPorDefecto(long esperaMs) {
        try {
            Thread.sleep(esperaMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Hilo interrumpido durante backoff SQLite", ie);
        }
    }
}
