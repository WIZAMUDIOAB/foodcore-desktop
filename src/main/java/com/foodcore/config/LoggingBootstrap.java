package com.foodcore.config;

import com.foodcore.util.FoodCorePaths;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Configura el enrutamiento de logs {@code java.util.logging} hacia SLF4J/Logback
 * y redirige la salida de archivos hacia {@code %LOCALAPPDATA%\FoodCoreERP\logs}.
 */
public final class LoggingBootstrap {

    public static final String PROP_LOG_DIR = "foodcore.log.dir";
    private static volatile boolean bridgeInstalled;

    private LoggingBootstrap() {
    }

    /**
     * Garantiza que {@code foodcore.log.dir} apunte al directorio mutable del usuario antes de inicializar Logback.
     */
    public static synchronized Path configureLogDirectory() {
        String configured = System.getProperty(PROP_LOG_DIR);
        Path logsDir = (configured != null && !configured.isBlank())
                ? Path.of(configured.trim()).toAbsolutePath().normalize()
                : FoodCorePaths.logsDir();
        try {
            Files.createDirectories(logsDir);
        } catch (IOException ex) {
            Logger.getLogger(LoggingBootstrap.class.getName()).log(
                    Level.FINE, "No se pudo pre-crear directorio de logs; Logback intentará crearlo", ex);
        }
        System.setProperty(PROP_LOG_DIR, logsDir.toString());
        return logsDir;
    }

    /**
     * Instala {@link SLF4JBridgeHandler} una sola vez para capturar logs JUL en Logback.
     */
    public static synchronized void installBridge() {
        configureLogDirectory();
        if (bridgeInstalled) {
            return;
        }
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
        bridgeInstalled = true;
    }
}
