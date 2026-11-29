package com.foodcore.model.dto;

/**
 * Contrato mínimo desacoplado de telemetría del sistema para evaluación de alertas críticas (PR-22).
 */
public interface SystemHealthSnapshot {

    boolean mysqlUp();

    double ramPorcentaje();

    long discoLibreBytes();
}
