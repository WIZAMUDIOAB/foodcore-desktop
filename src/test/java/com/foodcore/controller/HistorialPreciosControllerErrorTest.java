package com.foodcore.controller;

import com.foodcore.model.Insumo;
import com.foodcore.model.Producto;
import com.foodcore.service.HistorialPreciosService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifica que {@link HistorialPreciosController} resuelva entidades reales sin ocultar errores SQL
 * ni caer silenciosamente en {@code idEntidad = 1} (PR-05 / F-ERR-002).
 */
class HistorialPreciosControllerErrorTest {

    @Test
    @DisplayName("Propaga SQLException del catálogo en lugar de usar idEntidad = 1")
    void propagaErrorSqlSinFallbackSilencioso() {
        HistorialPreciosService failing = new HistorialPreciosService() {
            @Override
            public CatalogoPreciosData listarCatalogosPrecios() throws SQLException {
                throw new SQLException("Fallo de conexión simulado", "08001");
            }
        };

        SQLException ex = assertThrows(SQLException.class,
                () -> HistorialPreciosController.resolverIdEntidadParaAjuste("PRODUCTO", "Ceviche", failing));
        assertEquals("08001", ex.getSQLState());
    }

    @Test
    @DisplayName("Lanza IllegalStateException cuando el catálogo está vacío y resuelve ID exacto cuando existe")
    void fallaConCatalogoVacioYResuelveIdExacto() throws SQLException {
        HistorialPreciosService empty = new HistorialPreciosService() {
            @Override
            public CatalogoPreciosData listarCatalogosPrecios() {
                return new CatalogoPreciosData(List.of(), List.of());
            }
        };
        assertThrows(IllegalStateException.class,
                () -> HistorialPreciosController.resolverIdEntidadParaAjuste("PRODUCTO", "Inexistente", empty));

        Producto p1 = new Producto(1, 1, "P1", "Otro", "", BigDecimal.TEN, BigDecimal.ONE, true);
        Producto p2 = new Producto(42, 1, "P2", "Lomo Saltado", "", BigDecimal.TEN, BigDecimal.ONE, true);
        Insumo ins = new Insumo(77L, "Carne", "KG", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN);
        HistorialPreciosService populated = new HistorialPreciosService() {
            @Override
            public CatalogoPreciosData listarCatalogosPrecios() {
                return new CatalogoPreciosData(List.of(p1, p2), List.of(ins));
            }
        };

        assertEquals(42, HistorialPreciosController.resolverIdEntidadParaAjuste("PRODUCTO", "Lomo Saltado", populated));
        assertEquals(77, HistorialPreciosController.resolverIdEntidadParaAjuste("INSUMO", "Carne", populated));
    }
}
