package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * Fila cruda de venta consultada para formatos PLE SUNAT y resumen de período contable.
 */
public record VentaSunatRowDTO(
        int idVenta,
        String periodo,
        String fechaEmision,
        String fechaVencimiento,
        String tipoComprobante,
        String serie,
        String numero,
        String tipoDocCliente,
        String docCliente,
        String nombreCliente,
        BigDecimal subtotal,
        BigDecimal igv,
        BigDecimal total,
        String medioPago,
        String estado) {
}
