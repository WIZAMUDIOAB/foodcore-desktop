package com.foodcore.api;

import com.foodcore.api.security.AuthRateLimiter;
import com.foodcore.api.security.CorsPolicy;
import com.foodcore.api.security.JwtService;
import com.foodcore.config.ZeroConfigBootstrap;
import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.RuntimeConfigStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiServerLanRoutesUnitTest {

    private static final byte[] TEST_JWT_SECRET =
            "FoodCore-LanRoutes-Secret-Key-32BytesMin!".getBytes(StandardCharsets.UTF_8);

    private String prevPassProp;
    private String prevKeystoreProp;
    private String prevCertProp;
    private String prevDataDirProp;

    @BeforeEach
    void guardarPropiedades() {
        prevPassProp = System.getProperty(ApiServer.ENV_KEYSTORE_PASS);
        prevKeystoreProp = System.getProperty(ApiServer.ENV_KEYSTORE_PATH);
        prevCertProp = System.getProperty(ApiServer.ENV_CERT_PATH);
        prevDataDirProp = System.getProperty(FoodCorePaths.PROP_DATA_DIR);
    }

    @AfterEach
    void limpiarEstado() {
        RuntimeConfigStore.clear();
        restaurarPropiedad(ApiServer.ENV_KEYSTORE_PASS, prevPassProp);
        restaurarPropiedad(ApiServer.ENV_KEYSTORE_PATH, prevKeystoreProp);
        restaurarPropiedad(ApiServer.ENV_CERT_PATH, prevCertProp);
        restaurarPropiedad(FoodCorePaths.PROP_DATA_DIR, prevDataDirProp);
    }

    private static void restaurarPropiedad(String key, String previous) {
        if (previous == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previous);
        }
    }

    @Test
    @DisplayName("ApiServer auto-regenera keystore si falta y responde rutas móviles en HTTP y HTTPS")
    void autoRegeneraKeystoreYRespondeRutasMoviles(@TempDir Path tempDir) throws Exception {
        Properties props = ZeroConfigBootstrap.ensureBaseConfig(tempDir, k -> null, k -> null);
        Path keystorePath = tempDir.resolve("certs").resolve("keystore.jks");
        Path certPath = tempDir.resolve("certs").resolve("foodcore.cer");
        System.setProperty(FoodCorePaths.PROP_DATA_DIR, tempDir.toAbsolutePath().toString());
        System.setProperty(ApiServer.ENV_KEYSTORE_PASS, props.getProperty(ZeroConfigBootstrap.KEY_TLS_PASS));
        System.setProperty(ApiServer.ENV_KEYSTORE_PATH, keystorePath.toAbsolutePath().toString());
        System.setProperty(ApiServer.ENV_CERT_PATH, certPath.toAbsolutePath().toString());

        // Borrar keystore para verificar auto-renovación justo antes de encender Javalin
        Files.deleteIfExists(keystorePath);
        Files.deleteIfExists(certPath);

        int httpPort;
        int httpsPort;
        try (ServerSocket s1 = new ServerSocket(0); ServerSocket s2 = new ServerSocket(0)) {
            httpPort = s1.getLocalPort();
            httpsPort = s2.getLocalPort();
        }

        ApiServer server = ApiServer.crearServidorAislado(
                new JwtService(TEST_JWT_SECRET),
                new CorsPolicy(Set.of("http://localhost")),
                new AuthRateLimiter()
        );
        server.iniciar(httpPort, httpsPort);
        try {
            assertTrue(Files.isRegularFile(tempDir.resolve("certs").resolve("keystore.jks")));
            assertTrue(Files.isRegularFile(tempDir.resolve("certs").resolve("foodcore.cer")));

            Path uploadsDir = tempDir.resolve("uploads").resolve("platillos");
            Files.createDirectories(uploadsDir);
            Files.write(uploadsDir.resolve("burger-royal.png"), new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47});

            HttpClient client = crearHttpClientTrustAll();
            for (String base : new String[]{"http://127.0.0.1:" + httpPort, "https://127.0.0.1:" + httpsPort}) {
                HttpResponse<String> health = get(client, base + "/api/health");
                assertEquals(200, health.statusCode());
                assertTrue(health.body().contains("UP"));

                HttpResponse<String> rMozo = get(client, base + "/mozo");
                assertEquals(302, rMozo.statusCode());
                assertEquals("/mozo/", rMozo.headers().firstValue("Location").orElse(""));

                HttpResponse<String> rDash = get(client, base + "/dashboard");
                assertEquals(302, rDash.statusCode());
                assertEquals("/dashboard/", rDash.headers().firstValue("Location").orElse(""));

                HttpResponse<String> rKds = get(client, base + "/kds");
                assertEquals(302, rKds.statusCode());
                assertEquals("/kds/", rKds.headers().firstValue("Location").orElse(""));

                HttpResponse<String> dashHtml = get(client, base + "/dashboard/");
                assertEquals(200, dashHtml.statusCode());
                assertTrue(dashHtml.body().contains("/dashboard/css/dashboard.css"));
                assertTrue(dashHtml.body().contains("/dashboard/js/dashboard.js"));
                assertFalse(dashHtml.body().contains("+14.2%"));
                assertFalse(dashHtml.body().contains("+5.8%"));

                HttpResponse<String> kdsHtml = get(client, base + "/kds/");
                assertEquals(200, kdsHtml.statusCode());
                assertTrue(kdsHtml.body().contains("/kds/css/kds.css"));
                assertTrue(kdsHtml.body().contains("/kds/js/kds.js"));

                assertEquals(200, get(client, base + "/mozo/").statusCode());
                assertEquals(200, get(client, base + "/api/public/menu-digital").statusCode());
                assertEquals(200, get(client, base + "/uploads/platillos/burger-royal.png").statusCode());
            }
        } finally {
            server.detener();
        }
    }

    private static HttpResponse<String> get(HttpClient client, String url) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private static HttpClient crearHttpClientTrustAll() throws Exception {
        SSLContext sc = SSLContext.getInstance("TLS");
        sc.init(null, new TrustManager[]{new X509TrustManager() {
            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }

            @Override
            public void checkClientTrusted(X509Certificate[] certs, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] certs, String authType) {
            }
        }}, new SecureRandom());
        return HttpClient.newBuilder().sslContext(sc).build();
    }
}
