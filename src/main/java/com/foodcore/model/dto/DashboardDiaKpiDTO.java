package com.foodcore.model.dto;

import java.math.BigDecimal;

/**
 * KPIs consolidados del día para el dashboard gerencial de la API REST (PR-14).
 */
public record DashboardDiaKpiDTO(
        BigDecimal totalVentas,
        int transacciones,
        BigDecimal ticketPromedio,
        String platoTop,
        int platoTopUnidades,
        int mesasOcupadas,
        int mesasTotales) {
}
