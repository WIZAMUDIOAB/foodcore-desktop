package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * Ítem de top platos del día para el dashboard gerencial de la API REST (PR-14).
 */
public record DashboardTopPlatoDTO(
        int idProducto,
        String nombre,
        int unidades,
        BigDecimal ingresos) {
}
