package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * Agregado de ventas completadas por usuario/mozo para el tablero gerencial.
 */
public record VentaMozoResumenDTO(
        String username,
        String codigoRol,
        int pedidos,
        BigDecimal totalVentas,
        BigDecimal ticketPromedio) {
}
