package com.foodcore.util;

import java.math.BigDecimal;

/**
 * Formateador monetario canónico sin conversión intermedia a {@code double}.
 */
public final class MoneyFormatter {

    private MoneyFormatter() {
    }

    /**
     * Formatea un importe en soles con escala 2 ({@link java.math.RoundingMode#HALF_UP}).
     */
    public static String formatSoles(BigDecimal valor) {
        return "S/ " + ExcelMoneyCellWriter.normalizarMoneda(valor).toPlainString();
    }
}
