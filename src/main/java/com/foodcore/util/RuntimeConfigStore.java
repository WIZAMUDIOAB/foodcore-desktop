package com.foodcore.util;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Almacén en memoria sincronizado con {@code %LOCALAPPDATA%\FoodCoreERP\config.properties}
 * para soportar arranque Zero-Config manteniendo prioridad estricta de variables de entorno y {@code -D}.
 * Permanece vacío hasta que el bootstrap o asistente lo cargue explícitamente.
 */
public final class RuntimeConfigStore {

    private static final Logger LOGGER = Logger.getLogger(RuntimeConfigStore.class.getName());
    private static final Object LOCK = new Object();
    public static final String KEY_TLS_PASS = "tls.keystore.password";
    public static final String KEY_TLS_KEYSTORE_PATH = "tls.keystore.path";
    public static final String KEY_TLS_CERT_PATH = "tls.cert.path";
    public static final String KEY_JWT_SECRET = "jwt.secret";
    public static final String KEY_OFFLINE_DB_KEY = "offline.db.key";

    private static Properties activeProperties = new Properties();
    private static boolean loaded;

    private RuntimeConfigStore() {
    }

    /**
     * Carga propiedades desde {@code configFile} si existe en disco.
     */
    public static Properties loadFromFile(Path configFile) throws IOException {
        Properties props = new Properties();
        boolean exists = configFile != null && Files.isRegularFile(configFile);
        if (exists) {
            try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
        }
        synchronized (LOCK) {
            activeProperties = copyOf(props);
            loaded = exists;
        }
        return copyOf(props);
    }

    /**
     * Persiste {@code props} en {@code configFile} con permisos owner-only y actualiza la copia activa.
     */
    public static void saveAndApply(Path configFile, Properties props) throws IOException {
        if (configFile == null) {
            throw new IllegalArgumentException("configFile no puede ser nulo");
        }
        Properties toSave = copyOf(props);
        Path parent = configFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tempFile = Files.createTempFile(parent != null ? parent : Path.of("."), "config-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
                toSave.store(writer, "FoodCore ERP Runtime Configuration (Zero-Config)");
            }
            FoodCorePaths.restrictOwnerOnlyPermissions(tempFile);
            Files.move(tempFile, configFile, StandardCopyOption.REPLACE_EXISTING);
            FoodCorePaths.restrictOwnerOnlyPermissions(configFile);
        } finally {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ex) {
                LOGGER.log(Level.FINEST, "No se pudo limpiar archivo temporal de configuración", ex);
            }
        }
        synchronized (LOCK) {
            activeProperties = toSave;
            loaded = true;
        }
    }

    /**
     * Obtiene una propiedad activa recortada o {@code null} si no está definida.
     */
    public static String getProperty(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        synchronized (LOCK) {
            String val = activeProperties.getProperty(key);
            if (val == null) {
                return null;
            }
            String trimmed = val.trim();
            return trimmed.isEmpty() ? null : trimmed;
        }
    }

    /**
     * Retorna una copia defensiva de las propiedades cargadas actualmente.
     */
    public static Properties snapshot() {
        synchronized (LOCK) {
            return copyOf(activeProperties);
        }
    }

    /**
     * Indica si el almacén runtime fue cargado o guardado en la sesión actual.
     */
    public static boolean isLoaded() {
        synchronized (LOCK) {
            return loaded;
        }
    }

    /**
     * Limpia el estado en memoria (principalmente para aislamiento entre pruebas).
     */
    public static void clear() {
        synchronized (LOCK) {
            activeProperties = new Properties();
            loaded = false;
        }
    }

    private static Properties copyOf(Properties source) {
        Properties copy = new Properties();
        if (source != null) {
            for (String name : source.stringPropertyNames()) {
                String value = source.getProperty(name);
                if (value != null) {
                    copy.setProperty(name, value);
                }
            }
        }
        return copy;
    }
}
