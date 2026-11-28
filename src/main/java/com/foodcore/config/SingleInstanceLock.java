package com.foodcore.config;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Control de instancia única mediante {@link FileChannel#tryLock()} sobre {@code foodcore.lock}
 * para impedir múltiples procesos compitiendo por puertos 8080/8443/9090/3307.
 */
public final class SingleInstanceLock {

    private static final Logger LOGGER = Logger.getLogger(SingleInstanceLock.class.getName());
    private static final Object GLOBAL_LOCK = new Object();
    private static SingleInstanceLock activeGlobalLock;

    private final FileChannel channel;
    private final FileLock lock;
    private final Path lockFile;

    private SingleInstanceLock(Path lockFile, FileChannel channel, FileLock lock) {
        this.lockFile = lockFile;
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * Intenta adquirir un bloqueo exclusivo no bloqueante sobre {@code lockFile}.
     */
    public static Optional<SingleInstanceLock> tryAcquire(Path lockFile) throws IOException {
        if (lockFile == null) {
            throw new IllegalArgumentException("lockFile no puede ser nulo");
        }
        Path parent = lockFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        FileChannel ch = FileChannel.open(
                lockFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE
        );
        try {
            FileLock fl = ch.tryLock();
            if (fl == null) {
                ch.close();
                return Optional.empty();
            }
            try {
                ch.truncate(0);
                String meta = "pid=" + ProcessHandle.current().pid() + System.lineSeparator();
                ch.write(ByteBuffer.wrap(meta.getBytes(StandardCharsets.UTF_8)));
                ch.force(true);
            } catch (IOException writeEx) {
                LOGGER.log(Level.FINE, "No se pudo escribir PID en lockfile; lock sigue activo", writeEx);
            }
            return Optional.of(new SingleInstanceLock(lockFile, ch, fl));
        } catch (OverlappingFileLockException ex) {
            ch.close();
            return Optional.empty();
        } catch (IOException | RuntimeException ex) {
            ch.close();
            throw ex;
        }
    }

    /**
     * Adquiere y registra el lock global del proceso actual.
     */
    public static boolean acquireGlobal(Path lockFile) {
        synchronized (GLOBAL_LOCK) {
            if (activeGlobalLock != null) {
                return true;
            }
            try {
                Optional<SingleInstanceLock> acquired = tryAcquire(lockFile);
                if (acquired.isPresent()) {
                    activeGlobalLock = acquired.get();
                    return true;
                }
                return false;
            } catch (IOException ex) {
                LOGGER.log(Level.WARNING, "No se pudo abrir archivo de bloqueo único " + lockFile, ex);
                return false;
            }
        }
    }

    /**
     * Libera de forma idempotente el lock global si está activo.
     */
    public static void releaseGlobal() {
        synchronized (GLOBAL_LOCK) {
            if (activeGlobalLock != null) {
                activeGlobalLock.release();
                activeGlobalLock = null;
            }
        }
    }

    /**
     * Libera el {@link FileLock} y cierra el {@link FileChannel} de forma idempotente.
     */
    public void release() {
        try {
            if (lock != null && lock.isValid()) {
                lock.release();
            }
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Aviso liberando FileLock en " + lockFile, ex);
        }
        try {
            if (channel != null && channel.isOpen()) {
                channel.close();
            }
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Aviso cerrando FileChannel de lock en " + lockFile, ex);
        }
    }
}
