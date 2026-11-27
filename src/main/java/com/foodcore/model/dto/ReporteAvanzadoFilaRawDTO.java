package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * Fila agregada cruda para reportes analíticos avanzados por rango o carta.
 */
public record ReporteAvanzadoFilaRawDTO(
        String nombre,
        int cantidad,
        BigDecimal valorSecundario,
        BigDecimal valorPrincipal) {
}
