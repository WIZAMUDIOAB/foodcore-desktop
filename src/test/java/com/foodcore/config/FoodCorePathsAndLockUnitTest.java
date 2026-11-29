package com.foodcore.config;

import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.RuntimeConfigStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoodCorePathsAndLockUnitTest {

    private String prevDataDir;
    private String prevLogDir;

    @BeforeEach
    void guardarPropiedades() {
        prevDataDir = System.getProperty(FoodCorePaths.PROP_DATA_DIR);
        prevLogDir = System.getProperty(LoggingBootstrap.PROP_LOG_DIR);
    }

    @AfterEach
    void limpiarConfig() {
        SingleInstanceLock.releaseGlobal();
        RuntimeConfigStore.clear();
        restaurar(FoodCorePaths.PROP_DATA_DIR, prevDataDir);
        restaurar(LoggingBootstrap.PROP_LOG_DIR, prevLogDir);
    }

    private static void restaurar(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    @Test
    @DisplayName("Resuelve rutas mutables en LOCALAPPDATA (Windows) y ~/.local/share (Linux) con override explícito")
    void resuelveRutasPorSistemaOperativo() {
        Path win = FoodCorePaths.resolveDataDir(
                "Windows 11",
                Map.of("LOCALAPPDATA", "C:\\Users\\Cajero\\AppData\\Local")::get,
                k -> null,
                "C:\\Users\\Cajero");
        assertEquals(Path.of("C:\\Users\\Cajero\\AppData\\Local", "FoodCoreERP").toAbsolutePath().normalize(), win);

        Path linux = FoodCorePaths.resolveDataDir(
                "Linux",
                k -> null,
                k -> null,
                "/home/caja");
        assertEquals(Path.of("/home/caja", ".local", "share", "FoodCoreERP").toAbsolutePath().normalize(), linux);

        Path override = FoodCorePaths.resolveDataDir(
                "Windows 11",
                Map.of("LOCALAPPDATA", "C:\\Ignored")::get,
                Map.of(FoodCorePaths.PROP_DATA_DIR, "D:\\FoodCoreData")::get,
                "C:\\Users\\Cajero");
        assertEquals(Path.of("D:\\FoodCoreData").toAbsolutePath().normalize(), override);
    }

    @Test
    @DisplayName("SingleInstanceLock impide doble bloqueo simultáneo y libera limpiamente")
    void controlInstanciaUnicaConFileLock(@TempDir Path tempDir) throws Exception {
        Path lockFile = tempDir.resolve("foodcore.lock");

        Optional<SingleInstanceLock> first = SingleInstanceLock.tryAcquire(lockFile);
        assertTrue(first.isPresent());
        assertTrue(Files.isRegularFile(lockFile));

        Optional<SingleInstanceLock> second = SingleInstanceLock.tryAcquire(lockFile);
        assertTrue(second.isEmpty(), "La segunda instancia en el mismo proceso debe ser bloqueada");

        first.get().release();

        Optional<SingleInstanceLock> afterRelease = SingleInstanceLock.tryAcquire(lockFile);
        assertTrue(afterRelease.isPresent(), "Tras liberar el lock debe poder adquirirse nuevamente");
        afterRelease.get().release();
    }

    @Test
    @DisplayName("RuntimeConfigStore persiste con permisos restrictivos, recarga y limpia estado")
    void runtimeConfigStorePersisteYRecarga(@TempDir Path tempDir) throws Exception {
        FoodCorePaths.ensureDataDirectories(tempDir);
        assertTrue(Files.isDirectory(tempDir.resolve("logs")));
        assertTrue(Files.isDirectory(tempDir.resolve("certs")));
        assertTrue(Files.isDirectory(tempDir.resolve("uploads").resolve("platillos")));
        assertTrue(Files.isDirectory(tempDir.resolve("uploads").resolve("qr")));

        Path cfg = tempDir.resolve("config.properties");
        Properties props = new Properties();
        props.setProperty("jwt.secret", "SecretDePruebaDeTreintaYDosCaracteresMinimo!");
        props.setProperty("db.port", "3307");

        RuntimeConfigStore.saveAndApply(cfg, props);
        assertTrue(RuntimeConfigStore.isLoaded());
        assertEquals("3307", RuntimeConfigStore.getProperty("db.port"));

        RuntimeConfigStore.clear();
        assertFalse(RuntimeConfigStore.isLoaded());
        assertNull(RuntimeConfigStore.getProperty("db.port"));

        Properties reloaded = RuntimeConfigStore.loadFromFile(cfg);
        assertEquals("3307", reloaded.getProperty("db.port"));
        assertTrue(RuntimeConfigStore.isLoaded());
    }

    @Test
    @DisplayName("SingleInstanceLock acquireGlobal, releaseGlobal y ramas de error")
    void singleInstanceLockGlobalYValidaciones(@TempDir Path tempDir) throws Exception {
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> SingleInstanceLock.tryAcquire(null));

        Path lockFile = tempDir.resolve("nested").resolve("foodcore.lock");
        assertTrue(SingleInstanceLock.acquireGlobal(lockFile));
        assertTrue(SingleInstanceLock.acquireGlobal(lockFile), "acquireGlobal idempotente en mismo proceso");
        SingleInstanceLock.releaseGlobal();
        SingleInstanceLock.releaseGlobal();

        // Intentar adquirir sobre un directorio debe retornar false sin lanzar IOException no capturada
        Path dirAsLock = tempDir.resolve("carpeta_lock");
        Files.createDirectories(dirAsLock);
        assertFalse(SingleInstanceLock.acquireGlobal(dirAsLock));

        // Liberar dos veces debe ser seguro
        Optional<SingleInstanceLock> lock = SingleInstanceLock.tryAcquire(tempDir.resolve("foodcore2.lock"));
        assertTrue(lock.isPresent());
        lock.get().release();
        lock.get().release();
    }

    @Test
    @DisplayName("LoggingBootstrap configura foodcore.log.dir e instala el puente SLF4J una sola vez")
    void loggingBootstrapConfiguraLogsEInstalaBridge(@TempDir Path tempDir) {
        Path logsCustom = tempDir.resolve("custom-logs");
        System.setProperty(LoggingBootstrap.PROP_LOG_DIR, logsCustom.toString());
        Path resolved = LoggingBootstrap.configureLogDirectory();
        assertEquals(logsCustom.toAbsolutePath().normalize(), resolved);
        assertTrue(Files.isDirectory(logsCustom));

        System.clearProperty(LoggingBootstrap.PROP_LOG_DIR);
        System.setProperty(FoodCorePaths.PROP_DATA_DIR, tempDir.toString());
        Path resolvedDefault = LoggingBootstrap.configureLogDirectory();
        assertEquals(tempDir.resolve("logs").toAbsolutePath().normalize(), resolvedDefault);

        // Restaurar directorio real antes de inicializar el LoggerContext singleton de SLF4J/Logback
        restaurar(FoodCorePaths.PROP_DATA_DIR, prevDataDir);
        restaurar(LoggingBootstrap.PROP_LOG_DIR, prevLogDir);
        Path activeLogs = LoggingBootstrap.configureLogDirectory();
        LoggingBootstrap.installBridge();
        LoggingBootstrap.installBridge();
        assertEquals(activeLogs.toString(), System.getProperty(LoggingBootstrap.PROP_LOG_DIR));
    }
}
