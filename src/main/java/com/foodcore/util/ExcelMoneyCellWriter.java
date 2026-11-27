package com.foodcore.util;

import org.apache.poi.ss.usermodel.Cell;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Escritor centralizado de valores monetarios y decimales liquidables hacia celdas numéricas Apache POI.
 * Normaliza la escala a 2 decimales ({@link RoundingMode#HALF_UP}) antes de delegar a la frontera de la librería.
 */
public final class ExcelMoneyCellWriter {

    private static final BigDecimal CERO_ESCALA_2 = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private ExcelMoneyCellWriter() {
    }

    /**
     * Normaliza el importe a escala 2 ({@link RoundingMode#HALF_UP}) sin permitir valores nulos.
     */
    public static BigDecimal normalizarMoneda(BigDecimal valor) {
        return valor != null ? valor.setScale(2, RoundingMode.HALF_UP) : CERO_ESCALA_2;
    }

    /**
     * Escribe el importe exacto normalizado a escala 2 como valor numérico en una celda de Excel.
     */
    public static void writeMoney(Cell cell, BigDecimal amount) {
        writeScaled(cell, amount, 2);
    }

    /**
     * Escribe un valor decimal normalizado a {@code scale} decimales ({@link RoundingMode#HALF_UP}) en Excel.
     */
    public static void writeScaled(Cell cell, BigDecimal amount, int scale) {
        Objects.requireNonNull(cell, "La celda Excel de destino es obligatoria");
        if (scale < 0) {
            throw new IllegalArgumentException("La escala decimal no puede ser negativa: " + scale);
        }
        BigDecimal base = amount != null ? amount : BigDecimal.ZERO;
        BigDecimal normalizado = base.setScale(scale, RoundingMode.HALF_UP);
        cell.setCellValue(normalizado.doubleValue());
    }
}
