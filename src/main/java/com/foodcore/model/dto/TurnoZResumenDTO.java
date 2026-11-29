package com.foodcore.model.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Resumen consolidado por turno Z de caja para reportes PDF contables mensuales.
 */
public record TurnoZResumenDTO(
        int idTurno,
        BigDecimal saldoInicial,
        BigDecimal totalVentasEfectivo,
        BigDecimal totalVentasTarjeta,
        BigDecimal totalOtrosMedios,
        BigDecimal totalEgresos,
        BigDecimal saldoReal,
        BigDecimal diferencia,
        LocalDateTime fechaApertura) {
}
