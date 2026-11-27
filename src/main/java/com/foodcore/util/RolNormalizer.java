package com.foodcore.util;

import java.util.Locale;

/**
 * Normalización canónica de nombres de rol entre DAO, JWT y seguridad operativa.
 */
public final class RolNormalizer {

    private RolNormalizer() {
    }

    /**
     * Traduce alias históricos o de base de datos al rol canónico del sistema.
     */
    public static String normalizarRol(String rol) {
        if (rol == null) {
            return "";
        }
        String r = rol.trim().toUpperCase(Locale.ROOT);
        if ("ADMINISTRADOR".equals(r)) {
            return "ADMIN";
        }
        if ("COCINERO".equals(r)) {
            return "COCINA";
        }
        if ("MESERO".equals(r)) {
            return "MOZO";
        }
        if ("ALMACENERO".equals(r)) {
            return "ALMACEN";
        }
        return r;
    }
}
