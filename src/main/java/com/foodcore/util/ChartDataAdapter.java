package com.foodcore.util;

import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;

import java.math.BigDecimal;

/**
 * Adaptador centralizado para datos monetarios en gráficos JavaFX sin dispersar {@code .doubleValue()} en controladores.
 */
public final class ChartDataAdapter {

    private ChartDataAdapter() {
    }

    /**
     * Crea una porción de {@link PieChart.Data} normalizando el monto a escala 2 antes de adaptarlo a {@code double}.
     */
    public static PieChart.Data pieSlice(String label, BigDecimal amount) {
        BigDecimal normalizado = ExcelMoneyCellWriter.normalizarMoneda(amount);
        return new PieChart.Data(label, normalizado.doubleValue());
    }

    /**
     * Crea un punto {@link XYChart.Data} preservando {@link BigDecimal} como {@link Number} exacto.
     */
    public static XYChart.Data<String, Number> xyPoint(String category, BigDecimal amount) {
        return new XYChart.Data<>(category, ExcelMoneyCellWriter.normalizarMoneda(amount));
    }
}
