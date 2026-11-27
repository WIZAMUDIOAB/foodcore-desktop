package com.foodcore.api;

/**
 * Constantes de puertos, propiedades y variables de entorno de la API REST/TLS (PR-19).
 * Extraída como clase hoja para romper ciclos internos entre {@code ApiServer}, {@code ApiTlsConfigurator}
 * y {@code PublicMenuServerHelper}.
 */
public final class ApiConstants {

    public static final int DEFAULT_PORT = 8080;
    public static final int DEFAULT_HTTPS_PORT = 8443;
    public static final int DEFAULT_PUBLIC_MENU_PORT = 8081;
    public static final String ENV_PUBLIC_MENU_PORT = "FOODCORE_PUBLIC_MENU_PORT";
    public static final String PROP_PUBLIC_MENU_PORT = "api.public.menu.port";
    public static final String ENV_KEYSTORE_PASS = "FOODCORE_KEYSTORE_PASS";
    public static final String ENV_KEYSTORE_PATH = "FOODCORE_KEYSTORE_PATH";
    public static final String ENV_CERT_PATH = "FOODCORE_CERT_PATH";
    public static final int MIN_KEYSTORE_PASS_LENGTH = 8;

    private ApiConstants() {
    }
}
