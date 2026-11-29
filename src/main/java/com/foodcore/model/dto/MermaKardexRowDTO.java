package com.foodcore.model.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Fila cruda de movimientos de merma en el Kárdex de inventario para proyección en vistas.
 */
public record MermaKardexRowDTO(
        LocalDateTime fechaHora,
        String insumoNombre,
        String unidadMedida,
        BigDecimal cantidad,
        BigDecimal saldoPosterior,
        String observacion) {
}
