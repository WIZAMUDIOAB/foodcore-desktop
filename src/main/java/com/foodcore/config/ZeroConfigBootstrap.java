package com.foodcore.config;

import com.foodcore.net.LanNetworkDetector;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.RuntimeConfigStore;
import com.foodcore.util.TlsKeystoreManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Properties;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Orquestador Zero-Config de primer arranque:
 * genera secretos criptográficos fuertes, persiste {@code config.properties} con permisos restrictivos
 * y garantiza un keystore TLS válido sin requerir variables de entorno obligatorias.
 */
public final class ZeroConfigBootstrap {

    private static final Logger LOGGER = Logger.getLogger(ZeroConfigBootstrap.class.getName());
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    public static final String KEY_TLS_PASS = RuntimeConfigStore.KEY_TLS_PASS;
    public static final String KEY_TLS_KEYSTORE_PATH = RuntimeConfigStore.KEY_TLS_KEYSTORE_PATH;
    public static final String KEY_TLS_CERT_PATH = RuntimeConfigStore.KEY_TLS_CERT_PATH;
    public static final String KEY_JWT_SECRET = RuntimeConfigStore.KEY_JWT_SECRET;
    public static final String KEY_OFFLINE_DB_KEY = RuntimeConfigStore.KEY_OFFLINE_DB_KEY;

    private ZeroConfigBootstrap() {
    }

    /**
     * Inicializa {@code %LOCALAPPDATA%\FoodCoreERP} (o ruta configurada), genera secretos faltantes
     * en {@code config.properties} y prepara {@code certs/keystore.jks} + {@code certs/foodcore.cer}.
     */
    public static Properties ensureBaseConfig() throws IOException, GeneralSecurityException {
        return ensureBaseConfig(FoodCorePaths.dataDir(), System::getenv, System::getProperty);
    }

    /**
     * Variante parametrizable de auto-configuración para pruebas aisladas.
     */
    public static Properties ensureBaseConfig(
            Path dataDir,
            UnaryOperator<String> envLookup,
            UnaryOperator<String> propLookup) throws IOException, GeneralSecurityException {
        if (dataDir == null) {
            throw new IllegalArgumentException("dataDir no puede ser nulo");
        }
        UnaryOperator<String> env = envLookup != null ? envLookup : System::getenv;
        UnaryOperator<String> prop = propLookup != null ? propLookup : System::getProperty;

        FoodCorePaths.ensureDataDirectories(dataDir);
        Path configFile = dataDir.resolve("config.properties");
        Properties props = RuntimeConfigStore.loadFromFile(configFile);
        boolean modified = !Files.isRegularFile(configFile);

        String envKeystorePass = readOverride("FOODCORE_KEYSTORE_PASS", env, prop);
        String currentKsPass = trimToNull(props.getProperty(KEY_TLS_PASS));
        if (envKeystorePass == null && (currentKsPass == null || currentKsPass.length() < 12)) {
            props.setProperty(KEY_TLS_PASS, generateStrongUrlToken(24));
            modified = true;
        }

        String envJwtSecret = readOverride("FOODCORE_JWT_SECRET", env, prop);
        String currentJwt = trimToNull(props.getProperty(KEY_JWT_SECRET));
        if (envJwtSecret == null && (currentJwt == null || currentJwt.length() < 32)) {
            props.setProperty(KEY_JWT_SECRET, generateBase64Secret(32));
            modified = true;
        }

        String envOfflineKey = readOverride("FOODCORE_OFFLINE_DB_KEY", env, prop);
        String currentOffline = trimToNull(props.getProperty(KEY_OFFLINE_DB_KEY));
        if (envOfflineKey == null && currentOffline == null) {
            props.setProperty(KEY_OFFLINE_DB_KEY, generateStrongUrlToken(32));
            modified = true;
        }

        Path defaultKeystore = dataDir.resolve("certs").resolve("keystore.jks").toAbsolutePath().normalize();
        Path defaultCert = dataDir.resolve("certs").resolve("foodcore.cer").toAbsolutePath().normalize();
        if (trimToNull(props.getProperty(KEY_TLS_KEYSTORE_PATH)) == null) {
            props.setProperty(KEY_TLS_KEYSTORE_PATH, defaultKeystore.toString());
            modified = true;
        }
        if (trimToNull(props.getProperty(KEY_TLS_CERT_PATH)) == null) {
            props.setProperty(KEY_TLS_CERT_PATH, defaultCert.toString());
            modified = true;
        }

        if (modified) {
            RuntimeConfigStore.saveAndApply(configFile, props);
            LOGGER.info("Configuración Zero-Config persistida en " + configFile);
        }

        String effectiveKsPass = envKeystorePass != null ? envKeystorePass : props.getProperty(KEY_TLS_PASS);
        String envKsPath = readOverride("FOODCORE_KEYSTORE_PATH", env, prop);
        String envCertPath = readOverride("FOODCORE_CERT_PATH", env, prop);
        Path targetKeystore = envKsPath != null ? Path.of(envKsPath) : defaultKeystore;
        Path targetCert = envCertPath != null ? Path.of(envCertPath) : defaultCert;

        if (effectiveKsPass != null && effectiveKsPass.length() >= 8) {
            char[] passChars = effectiveKsPass.toCharArray();
            try {
                String activeLanIp = LanNetworkDetector.detectarIpLanPrincipal();
                TlsKeystoreManager.ensureKeystoreReady(targetKeystore, targetCert, passChars, activeLanIp);
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "Aviso preparando keystore TLS en bootstrap Zero-Config", ex);
                throw ex;
            } finally {
                Arrays.fill(passChars, '\0');
            }
        }
        return props;
    }

    /**
     * Verifica si existen credenciales de base de datos válidas entre entorno, propiedades o {@link RuntimeConfigStore}.
     */
    public static boolean hasValidDatabaseConfig() {
        return hasValidDatabaseConfig(System::getenv, System::getProperty);
    }

    /**
     * Variante testeable de {@link #hasValidDatabaseConfig()}.
     */
    public static boolean hasValidDatabaseConfig(
            UnaryOperator<String> envLookup,
            UnaryOperator<String> propLookup) {
        UnaryOperator<String> env = envLookup != null ? envLookup : System::getenv;
        UnaryOperator<String> prop = propLookup != null ? propLookup : System::getProperty;

        String appPass = firstNonBlank(readOverride("FOODCORE_DB_PASS", env, prop),
                RuntimeConfigStore.getProperty("db.password"));
        String migPass = firstNonBlank(readOverride("FOODCORE_MIGRATOR_PASS", env, prop),
                RuntimeConfigStore.getProperty("db.migrator.password"));
        if (appPass == null || migPass == null) {
            return false;
        }

        String appUser = firstNonBlank(readOverride("FOODCORE_DB_USER", env, prop),
                RuntimeConfigStore.getProperty("db.user"), "foodcore_app");
        String migUser = firstNonBlank(readOverride("FOODCORE_MIGRATOR_USER", env, prop),
                RuntimeConfigStore.getProperty("db.migrator.user"), "foodcore_migrator");
        return !appUser.equalsIgnoreCase(migUser);
    }

    /**
     * Prueba la conexión TLS con un servidor MySQL externo para las cuentas app y migrador.
     */
    public static boolean testExternalDatabaseConnection(Properties props) throws SQLException {
        ConexionBD.DatabaseConfig cfg = ConexionBD.validarConfiguracion(props, k -> null);
        try (Connection cMig = DriverManager.getConnection(
                cfg.jdbcUrl(), cfg.migratorUser(), cfg.migratorPassword());
             Connection cApp = DriverManager.getConnection(
                cfg.jdbcUrl(), cfg.appUser(), cfg.appPassword())) {
            return cMig.isValid(3) && cApp.isValid(3);
        }
    }

    /**
     * Valida y guarda la configuración de servidor MySQL externo en {@code config.properties}.
     */
    public static void saveExternalDatabaseConfig(Properties props) throws IOException {
        ConexionBD.DatabaseConfig cfg = ConexionBD.validarConfiguracion(props, k -> null);
        Properties merged = RuntimeConfigStore.loadFromFile(FoodCorePaths.configFile());
        for (String key : props.stringPropertyNames()) {
            merged.setProperty(key, props.getProperty(key));
        }
        merged.setProperty("db.url", cfg.jdbcUrl());
        RuntimeConfigStore.saveAndApply(FoodCorePaths.configFile(), merged);
    }

    /**
     * Genera un secreto de {@code numBytes} aleatorios codificado en Base64 estándar.
     */
    public static String generateBase64Secret(int numBytes) {
        byte[] bytes = new byte[numBytes];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * Genera una contraseña fuerte segura para URL/SQL/keystore sin comillas ni espacios.
     */
    public static String generateStrongUrlToken(int numBytes) {
        byte[] bytes = new byte[numBytes];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String readOverride(
            String key, UnaryOperator<String> envLookup, UnaryOperator<String> propLookup) {
        String sysVal = trimToNull(propLookup.apply(key));
        if (sysVal != null) {
            return sysVal;
        }
        return trimToNull(envLookup.apply(key));
    }

    private static String firstNonBlank(String... values) {
        for (String val : values) {
            String trimmed = trimToNull(val);
            if (trimmed != null && !trimmed.startsWith("${")) {
                return trimmed;
            }
        }
        return null;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
