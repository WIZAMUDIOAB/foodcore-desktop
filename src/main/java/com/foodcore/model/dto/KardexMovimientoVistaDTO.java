package com.foodcore.model.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Proyección tabular de movimientos recientes del Kárdex de insumos.
 */
public record KardexMovimientoVistaDTO(
        LocalDateTime fechaHora,
        String tipoMovimiento,
        String referenciaTipo,
        String insumoNombre,
        String unidadMedida,
        BigDecimal cantidad,
        BigDecimal saldoPosterior,
        String usuario) {
}
