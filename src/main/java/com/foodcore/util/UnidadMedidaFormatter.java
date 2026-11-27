package com.foodcore.util;

import java.math.BigDecimal;

/**
 * Puente de compatibilidad hacia {@link com.foodcore.model.UnidadMedidaFormatter}.
 */
public final class UnidadMedidaFormatter {

    private UnidadMedidaFormatter() {
    }

    public static String normalizarCodigo(String unidadMedida) {
        return com.foodcore.model.UnidadMedidaFormatter.normalizarCodigo(unidadMedida);
    }

    public static String formatearSufijo(String unidadMedida) {
        return com.foodcore.model.UnidadMedidaFormatter.formatearSufijo(unidadMedida);
    }

    public static String formatear(BigDecimal cantidad, String unidadMedida) {
        return com.foodcore.model.UnidadMedidaFormatter.formatear(cantidad, unidadMedida);
    }

    public static String formatear(BigDecimal cantidad, String unidadMedida, boolean incluirSignoPositivo) {
        return com.foodcore.model.UnidadMedidaFormatter.formatear(cantidad, unidadMedida, incluirSignoPositivo);
    }
}
