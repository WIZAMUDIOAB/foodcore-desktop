package com.foodcore.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Utilidad de parseo y normalización monetaria exacta en {@link BigDecimal} para la frontera JSON REST.
 */
final class JsonMoneyParser {

    static final int ESCALA_MONETARIA = 2;
    static final RoundingMode MODO_REDONDEO = RoundingMode.HALF_UP;

    private JsonMoneyParser() {
    }

    static JsonNode readTreeExact(ObjectMapper mapper, String json) throws JsonProcessingException {
        return mapper.reader()
                .with(JsonNodeFactory.withExactBigDecimals(true))
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree(json);
    }

    static BigDecimal parseNonNegative(JsonNode parent, String field, BigDecimal defaultIfMissing) {
        if (parent == null || !parent.hasNonNull(field)) {
            return defaultIfMissing != null ? money(defaultIfMissing) : null;
        }
        JsonNode node = parent.get(field);
        final BigDecimal parsed;
        if (node.isBigDecimal() || node.isIntegralNumber()) {
            parsed = node.decimalValue();
        } else if (node.isFloatingPointNumber()) {
            double raw = node.doubleValue();
            if (Double.isNaN(raw) || Double.isInfinite(raw)) {
                throw new IllegalArgumentException("Valor monetario no finito en campo '" + field + "'.");
            }
            parsed = new BigDecimal(node.asText().trim());
        } else if (node.isTextual()) {
            String raw = node.asText().trim();
            if (raw.isEmpty()) {
                throw new IllegalArgumentException("Valor monetario vacío en campo '" + field + "'.");
            }
            String lower = raw.toLowerCase(Locale.ROOT);
            if ("nan".equals(lower) || lower.contains("infinity")) {
                throw new IllegalArgumentException("Valor monetario no finito en campo '" + field + "'.");
            }
            try {
                parsed = new BigDecimal(raw);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Valor monetario inválido en campo '" + field + "'.", ex);
            }
        } else {
            throw new IllegalArgumentException("Tipo inválido para campo monetario '" + field + "'.");
        }

        if (parsed.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("El campo '" + field + "' no puede ser negativo.");
        }
        return parsed.setScale(ESCALA_MONETARIA, MODO_REDONDEO);
    }

    static BigDecimal money(BigDecimal value) {
        return value != null
                ? value.setScale(ESCALA_MONETARIA, MODO_REDONDEO)
                : BigDecimal.ZERO.setScale(ESCALA_MONETARIA, MODO_REDONDEO);
    }
}
