package com.foodcore.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Proveedor centralizado de la versión de aplicación desde {@code application.properties}.
 */
public final class AppVersion {

    private static final Logger LOGGER = Logger.getLogger(AppVersion.class.getName());
    private static final String FALLBACK_VERSION = "5.9.0";
    private static final String VERSION = cargarVersion();

    private AppVersion() {
    }

    public static String version() {
        return VERSION;
    }

    public static String displayTag() {
        return "v" + VERSION;
    }

    public static String appTitle(String context) {
        if (context == null || context.isBlank()) {
            return "FoodCore ERP " + displayTag();
        }
        return "FoodCore ERP " + displayTag() + " - " + context.trim();
    }

    private static String cargarVersion() {
        Properties props = new Properties();
        try (InputStream is = AppVersion.class.getResourceAsStream("/application.properties")) {
            if (is != null) {
                props.load(is);
                String raw = props.getProperty("app.version");
                if (raw != null && !raw.isBlank()) {
                    return raw.trim();
                }
            }
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "No se pudo leer app.version desde application.properties; usando fallback.", ex);
        }
        return FALLBACK_VERSION;
    }
}
