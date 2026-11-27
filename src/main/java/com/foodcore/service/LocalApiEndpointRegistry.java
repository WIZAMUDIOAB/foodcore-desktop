package com.foodcore.service;

import java.io.InputStream;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Registro desacoplado de la instancia activa de {@link LocalApiEndpointPort} (PR-20).
 */
public final class LocalApiEndpointRegistry {

    private static final Logger LOGGER = Logger.getLogger(LocalApiEndpointRegistry.class.getName());
    private static final AtomicReference<LocalApiEndpointPort> PORT_REF =
            new AtomicReference<>(new DefaultLocalApiEndpointPort());

    private LocalApiEndpointRegistry() {
    }

    public static void register(LocalApiEndpointPort port) {
        if (port != null) {
            PORT_REF.set(port);
        }
    }

    public static LocalApiEndpointPort get() {
        return PORT_REF.get();
    }

    public static int leerPuertoPublicoMenuConfigurado() {
        String configured = leerVariableOPropiedad(LocalApiEndpointPort.ENV_PUBLIC_MENU_PORT);
        if (configured != null) {
            try {
                int parsed = Integer.parseInt(configured);
                if (parsed >= 0 && parsed <= 65535) {
                    return parsed;
                }
            } catch (NumberFormatException e) {
                LOGGER.log(Level.FINEST,
                        "Puerto inválido en " + LocalApiEndpointPort.ENV_PUBLIC_MENU_PORT, e);
            }
        }
        Properties props = new Properties();
        try (InputStream is = LocalApiEndpointRegistry.class.getResourceAsStream("/application.properties")) {
            if (is != null) {
                props.load(is);
                String val = props.getProperty(LocalApiEndpointPort.PROP_PUBLIC_MENU_PORT);
                if (val != null && !val.isBlank()) {
                    int parsed = Integer.parseInt(val.trim());
                    if (parsed >= 0 && parsed <= 65535) {
                        return parsed;
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Usando puerto de menú público por defecto 8081", e);
        }
        return LocalApiEndpointPort.DEFAULT_PUBLIC_MENU_PORT;
    }

    private static String leerVariableOPropiedad(String name) {
        String sysProp = System.getProperty(name);
        if (sysProp != null && !sysProp.isBlank()) {
            return sysProp.trim();
        }
        String envVal = System.getenv(name);
        if (envVal != null && !envVal.isBlank()) {
            return envVal.trim();
        }
        return null;
    }

    private static final class DefaultLocalApiEndpointPort implements LocalApiEndpointPort {
        @Override
        public boolean isRunning() {
            return false;
        }

        @Override
        public int getPuertoActual() {
            return DEFAULT_PORT;
        }

        @Override
        public int getPuertoHttpsActual() {
            return DEFAULT_HTTPS_PORT;
        }

        @Override
        public int getPuertoMenuPublicoActual() {
            return -1;
        }
    }
}
