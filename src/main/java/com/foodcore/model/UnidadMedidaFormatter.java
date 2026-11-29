package com.foodcore.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Formateador de unidades de medida de dominio según SPEC-FOODCORE-v1.2 (§1.1):
 * UNIDAD (entero), KG (hasta 3 decimales), GR/ML (entero), LT (hasta 2 decimales).
 */
public final class UnidadMedidaFormatter {

    private UnidadMedidaFormatter() {
    }

    public static String normalizarCodigo(String unidadMedida) {
        if (unidadMedida == null || unidadMedida.isBlank()) {
            return "UNIDAD";
        }
        String u = unidadMedida.trim().toUpperCase();
        return switch (u) {
            case "UND", "UNID", "UNIDADES", "UNIDAD", "U" -> "UNIDAD";
            case "KG", "KILO", "KILOS", "KILOGRAMO", "KILOGRAMOS" -> "KG";
            case "GR", "G", "GRAMO", "GRAMOS" -> "GR";
            case "ML", "MILILITRO", "MILILITROS" -> "ML";
            case "LT", "L", "LITRO", "LITROS" -> "LT";
            default -> "UNIDAD";
        };
    }

    public static String formatearSufijo(String unidadMedida) {
        String codigo = normalizarCodigo(unidadMedida);
        return switch (codigo) {
            case "KG" -> "kg";
            case "GR" -> "gr";
            case "ML" -> "ml";
            case "LT" -> "L";
            default -> "Unds";
        };
    }

    public static String formatear(BigDecimal cantidad, String unidadMedida) {
        return formatear(cantidad, unidadMedida, false);
    }

    public static String formatear(BigDecimal cantidad, String unidadMedida, boolean incluirSignoPositivo) {
        BigDecimal valor = cantidad != null ? cantidad : BigDecimal.ZERO;
        String codigo = normalizarCodigo(unidadMedida);
        String sufijo = formatearSufijo(codigo);

        String numeroFormateado = switch (codigo) {
            case "KG" -> formatearHastaDecimales(valor, 3);
            case "LT" -> formatearHastaDecimales(valor, 2);
            case "GR", "ML", "UNIDAD" -> valor.setScale(0, RoundingMode.HALF_UP).toPlainString();
            default -> valor.setScale(0, RoundingMode.HALF_UP).toPlainString();
        };

        if (incluirSignoPositivo && valor.compareTo(BigDecimal.ZERO) > 0 && !numeroFormateado.startsWith("+")) {
            return "+" + numeroFormateado + " " + sufijo;
        }
        return numeroFormateado + " " + sufijo;
    }

    private static String formatearHastaDecimales(BigDecimal valor, int maxDecimales) {
        BigDecimal redondeado = valor.setScale(maxDecimales, RoundingMode.HALF_UP).stripTrailingZeros();
        if (redondeado.scale() < 0) {
            redondeado = redondeado.setScale(0, RoundingMode.UNNECESSARY);
        }
        return redondeado.toPlainString();
    }
}
