package com.foodcore.config;

import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.RuntimeConfigStore;
import com.foodcore.util.TlsKeystoreManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TlsKeystoreAndZeroConfigUnitTest {

    @AfterEach
    void limpiarEstado() {
        RuntimeConfigStore.clear();
        System.clearProperty(FoodCorePaths.PROP_DATA_DIR);
    }

    @Test
    @DisplayName("SelfSignedCertGenerator y TlsKeystoreManager regeneran automáticamente si cambia la IP LAN o contraseña")
    void autoRenovacionTlsPorIpYPassword(@TempDir Path tempDir) throws Exception {
        Path ksPath = tempDir.resolve("certs").resolve("keystore.jks");
        Path certPath = tempDir.resolve("certs").resolve("foodcore.cer");
        char[] pass1 = "ClaveFuerteTls#2026".toCharArray();

        // 1. Genera desde cero con IP LAN inicial
        KeyStore ks1 = TlsKeystoreManager.ensureKeystoreReady(ksPath, certPath, pass1, "192.168.1.50");
        assertTrue(Files.isRegularFile(ksPath));
        assertTrue(Files.isRegularFile(certPath));
        X509Certificate cert1 = (X509Certificate) ks1.getCertificate("foodcore");
        assertNotNull(cert1);
        assertTrue(TlsKeystoreManager.certificadoIncluyeIpSan(cert1, "127.0.0.1"));
        assertTrue(TlsKeystoreManager.certificadoIncluyeIpSan(cert1, "192.168.1.50"));

        // 2. Reutiliza sin regenerar cuando contraseña e IP coinciden
        byte[] bytesAntes = Files.readAllBytes(ksPath);
        TlsKeystoreManager.ensureKeystoreReady(ksPath, certPath, pass1, "192.168.1.50");
        assertTrue(Arrays.equals(bytesAntes, Files.readAllBytes(ksPath)),
                "No debe regenerar el keystore cuando la IP LAN y contraseña siguen vigentes");

        // 3. Regenera automáticamente al cambiar la IP Wi-Fi
        KeyStore ks2 = TlsKeystoreManager.ensureKeystoreReady(ksPath, certPath, pass1, "192.168.18.99");
        X509Certificate cert2 = (X509Certificate) ks2.getCertificate("foodcore");
        assertTrue(TlsKeystoreManager.certificadoIncluyeIpSan(cert2, "192.168.18.99"));
        assertFalse(TlsKeystoreManager.certificadoIncluyeIpSan(cert2, "192.168.1.50"));

        // 4. Regenera automáticamente si se pierde foodcore.cer o cambia la contraseña
        Files.deleteIfExists(certPath);
        char[] pass2 = "NuevaClaveTls#2027".toCharArray();
        KeyStore ks3 = TlsKeystoreManager.ensureKeystoreReady(ksPath, certPath, pass2, "192.168.18.99");
        assertTrue(Files.isRegularFile(certPath));
        assertNotNull(ks3.getCertificate("foodcore"));
    }

    @Test
    @DisplayName("ZeroConfigBootstrap genera secretos en config.properties y respeta overrides de entorno")
    void zeroConfigBootstrapGeneraYRespetaOverrides(@TempDir Path tempDir) throws Exception {
        Properties props = ZeroConfigBootstrap.ensureBaseConfig(tempDir, k -> null, k -> null);

        Path configFile = tempDir.resolve("config.properties");
        assertTrue(Files.isRegularFile(configFile));
        assertTrue(props.getProperty(ZeroConfigBootstrap.KEY_TLS_PASS).length() >= 12);
        assertTrue(props.getProperty(ZeroConfigBootstrap.KEY_JWT_SECRET).length() >= 32);
        assertNotNull(props.getProperty(ZeroConfigBootstrap.KEY_OFFLINE_DB_KEY));
        assertTrue(Files.isRegularFile(tempDir.resolve("certs").resolve("keystore.jks")));
        assertTrue(Files.isRegularFile(tempDir.resolve("certs").resolve("foodcore.cer")));

        String jwtGenerado = props.getProperty(ZeroConfigBootstrap.KEY_JWT_SECRET);
        Properties segunda = ZeroConfigBootstrap.ensureBaseConfig(tempDir, k -> null, k -> null);
        assertEquals(jwtGenerado, segunda.getProperty(ZeroConfigBootstrap.KEY_JWT_SECRET));

        // Sin credenciales BD no reporta BD válida; con overrides sí
        assertFalse(ZeroConfigBootstrap.hasValidDatabaseConfig(k -> null, k -> null));
        assertTrue(ZeroConfigBootstrap.hasValidDatabaseConfig(
                Map.of(
                        "FOODCORE_DB_PASS", "App#123456",
                        "FOODCORE_MIGRATOR_PASS", "Mig#123456"
                )::get,
                k -> null));
    }

    @Test
    @DisplayName("ZeroConfigBootstrap regenera secretos débiles, respeta overrides y guarda config externa")
    void zeroConfigRamasOverridesYConfigExterna(@TempDir Path tempDir) throws Exception {
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> ZeroConfigBootstrap.ensureBaseConfig(null, k -> null, k -> null));

        // 1. Archivo previo con valores débiles debe auto-corregirse
        FoodCorePaths.ensureDataDirectories(tempDir);
        Properties weak = new Properties();
        weak.setProperty(ZeroConfigBootstrap.KEY_TLS_PASS, "corta");
        weak.setProperty(ZeroConfigBootstrap.KEY_JWT_SECRET, "corta");
        RuntimeConfigStore.saveAndApply(tempDir.resolve("config.properties"), weak);

        Properties upgraded = ZeroConfigBootstrap.ensureBaseConfig(tempDir, k -> null, k -> null);
        assertTrue(upgraded.getProperty(ZeroConfigBootstrap.KEY_TLS_PASS).length() >= 12);
        assertTrue(upgraded.getProperty(ZeroConfigBootstrap.KEY_JWT_SECRET).length() >= 32);

        // 2. Overrides completos de entorno/propiedades evitan re-generar keystore propio
        Path extKs = tempDir.resolve("override").resolve("custom.jks");
        Path extCert = tempDir.resolve("override").resolve("custom.cer");
        Map<String, String> env = Map.of(
                "FOODCORE_KEYSTORE_PASS", "OverrideTlsPass#2026",
                "FOODCORE_JWT_SECRET", "OverrideJwtSecretBase64ConAlMenos32Caracteres!",
                "FOODCORE_OFFLINE_DB_KEY", "OverrideOfflineDbKeyMuyLargaSegura2026",
                "FOODCORE_KEYSTORE_PATH", extKs.toString(),
                "FOODCORE_CERT_PATH", extCert.toString()
        );
        ZeroConfigBootstrap.ensureBaseConfig(tempDir.resolve("empty-cfg"), env::get, k -> null);
        assertTrue(Files.isRegularFile(extKs));
        assertTrue(Files.isRegularFile(extCert));

        // 3. Validaciones de hasValidDatabaseConfig y saveExternalDatabaseConfig
        assertFalse(ZeroConfigBootstrap.hasValidDatabaseConfig(
                Map.of("FOODCORE_DB_PASS", "${PLACEHOLDER}", "FOODCORE_MIGRATOR_PASS", "Mig#123")::get, k -> null));
        assertFalse(ZeroConfigBootstrap.hasValidDatabaseConfig(
                Map.of("FOODCORE_DB_PASS", "App#123", "FOODCORE_MIGRATOR_PASS", "   ")::get, k -> null));
        assertFalse(ZeroConfigBootstrap.hasValidDatabaseConfig(
                Map.of(
                        "FOODCORE_DB_PASS", "App#123",
                        "FOODCORE_MIGRATOR_PASS", "Mig#123",
                        "FOODCORE_DB_USER", "same_user",
                        "FOODCORE_MIGRATOR_USER", "SAME_USER"
                )::get, k -> null));

        System.setProperty(FoodCorePaths.PROP_DATA_DIR, tempDir.resolve("ext-save").toString());
        Properties dbProps = new Properties();
        dbProps.setProperty("db.host", "127.0.0.1");
        dbProps.setProperty("db.port", "3306");
        dbProps.setProperty("db.name", "foodcore");
        dbProps.setProperty("db.sslMode", "REQUIRED");
        dbProps.setProperty("db.user", "foodcore_app");
        dbProps.setProperty("db.password", "AppExt#2026");
        dbProps.setProperty("db.migrator.user", "foodcore_migrator");
        dbProps.setProperty("db.migrator.password", "MigExt#2026");
        ZeroConfigBootstrap.saveExternalDatabaseConfig(dbProps);

        assertTrue(ZeroConfigBootstrap.hasValidDatabaseConfig(k -> null, k -> null));
        assertTrue(RuntimeConfigStore.getProperty("db.url").contains("3306/foodcore"));

        // 4. testExternalDatabaseConnection y métodos sin argumentos
        int closedPort;
        try (ServerSocket ss = new ServerSocket(0)) {
            closedPort = ss.getLocalPort();
        }
        dbProps.setProperty("db.port", String.valueOf(closedPort));
        dbProps.setProperty("db.url",
                "jdbc:mysql://127.0.0.1:" + closedPort + "/foodcore?sslMode=REQUIRED&connectTimeout=200&socketTimeout=200");
        org.junit.jupiter.api.Assertions.assertThrows(
                SQLException.class, () -> ZeroConfigBootstrap.testExternalDatabaseConnection(dbProps));

        // Sobrecargas sin argumentos usando PROP_DATA_DIR
        String prevPass = System.getProperty("FOODCORE_KEYSTORE_PASS");
        String prevKs = System.getProperty("FOODCORE_KEYSTORE_PATH");
        String prevCert = System.getProperty("FOODCORE_CERT_PATH");
        try {
            Path isolatedDir = tempDir.resolve("no-args-dir");
            System.setProperty("FOODCORE_KEYSTORE_PASS", "PropTlsPass#2026");
            System.setProperty("FOODCORE_KEYSTORE_PATH", isolatedDir.resolve("certs").resolve("k.jks").toString());
            System.setProperty("FOODCORE_CERT_PATH", isolatedDir.resolve("certs").resolve("c.cer").toString());
            System.setProperty(FoodCorePaths.PROP_DATA_DIR, isolatedDir.toString());
            Properties noArgProps = ZeroConfigBootstrap.ensureBaseConfig();
            assertNotNull(noArgProps);
            ZeroConfigBootstrap.hasValidDatabaseConfig();
        } finally {
            restoreProp("FOODCORE_KEYSTORE_PASS", prevPass);
            restoreProp("FOODCORE_KEYSTORE_PATH", prevKs);
            restoreProp("FOODCORE_CERT_PATH", prevCert);
        }
    }

    private static void restoreProp(String key, String previous) {
        if (previous == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previous);
        }
    }
}
