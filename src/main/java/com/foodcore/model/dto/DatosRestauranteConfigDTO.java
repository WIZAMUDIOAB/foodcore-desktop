package com.foodcore.model.dto;

/**
 * Datos maestros de configuración de restaurante y su impresora principal.
 */
public record DatosRestauranteConfigDTO(
        String nombreRestaurante,
        String direccion,
        String telefono,
        String ruc,
        String nombreImpresora) {
}
