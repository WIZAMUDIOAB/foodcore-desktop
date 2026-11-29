package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * Datos base de precio de venta, costo estimado y costo de receta para cálculo de rentabilidad por plato.
 */
public record RentabilidadProductoRawDTO(
        String nombreProducto,
        BigDecimal precioVenta,
        BigDecimal costoEstimado,
        BigDecimal costoReceta) {
}
