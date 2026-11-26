package com.foodcore.controller;

import com.foodcore.exception.CodigoError;
import com.foodcore.exception.NegocioException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica que {@link MozoOrderController} solo encola en modo offline ante errores reales
 * de conectividad y nunca traga errores de negocio o validación (PR-05).
 */
class MozoOrderOfflineFallbackTest {

    @Test
    @DisplayName("Clasifica exclusivamente errores de red o SQLState 08 como fallos de conectividad")
    void clasificaErroresDeConectividadVsNegocio() {
        assertTrue(MozoOrderController.esErrorDeConectividad(new ConnectException("Connection refused")));
        assertTrue(MozoOrderController.esErrorDeConectividad(new SQLException("Link down", "08S01")));
        assertTrue(MozoOrderController.esErrorDeConectividad(
                new RuntimeException("Wrapper", new SQLException("Communications link failure"))));

        assertFalse(MozoOrderController.esErrorDeConectividad(
                new NegocioException(CodigoError.CONFLICTO_ESTADO, "Mesa 05 ocupada")));
        assertFalse(MozoOrderController.esErrorDeConectividad(new SQLException("Duplicate entry", "23000")));
        assertFalse(MozoOrderController.esErrorDeConectividad(new IllegalArgumentException("Datos inválidos")));
    }
}
