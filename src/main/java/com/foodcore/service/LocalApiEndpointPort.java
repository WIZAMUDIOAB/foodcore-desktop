package com.foodcore.service;

/**
 * Puerto invertido de consulta sobre el estado y puertos activos de la API REST/Menú QR local (PR-20).
 * Rompe los ciclos {@code service -> api} permitiendo que {@code TunnelService} y {@code SistemaMonitorService}
 * consulten la API sin depender de {@code ApiServer}.
 */
public interface LocalApiEndpointPort {

    int DEFAULT_PORT = 8080;
    int DEFAULT_HTTPS_PORT = 8443;
    int DEFAULT_PUBLIC_MENU_PORT = 8081;
    String ENV_PUBLIC_MENU_PORT = "FOODCORE_PUBLIC_MENU_PORT";
    String PROP_PUBLIC_MENU_PORT = "api.public.menu.port";

    boolean isRunning();

    int getPuertoActual();

    int getPuertoHttpsActual();

    int getPuertoMenuPublicoActual();
}
