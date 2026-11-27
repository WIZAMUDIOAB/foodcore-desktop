package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * Venta reciente del día para el dashboard gerencial de la API REST (PR-14).
 */
public record DashboardVentaRecienteDTO(
        int idVenta,
        String numeroComprobante,
        String tipoComprobante,
        BigDecimal total,
        String medioPago,
        String fechaHora,
        String mozo) {
}
