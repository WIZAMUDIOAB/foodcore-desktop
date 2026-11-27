package com.foodcore.model.dto;

import java.time.LocalDate;

/**
 * Registro crudo de documento/contrato con fecha de vencimiento para evaluación de alertas de RRHH.
 */
public record VencimientoPersonalRawDTO(
        String nombreColaborador,
        String cargo,
        String nombreDocumento,
        LocalDate fechaVencimiento) {
}
