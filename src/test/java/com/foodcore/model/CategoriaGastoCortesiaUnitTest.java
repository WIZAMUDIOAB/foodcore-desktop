package com.foodcore.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoriaGastoCortesiaUnitTest {

    @Test
    @DisplayName("Incluye categoría Cortesía (CORTESIA) en catálogo Java y migración idempotente V27")
    void incluyeCortesiaEnCatalogoYMigracion() throws Exception {
        CategoriaGasto.CategoriaPredefinida cortesia = CategoriaGasto.CategoriaPredefinida.CORTESIA;
        assertEquals("CORTESIA", cortesia.getCodigo());
        assertEquals("Cortesía", cortesia.getNombre());

        CategoriaGasto dto = cortesia.toCategoriaGasto(7);
        assertEquals(7, dto.getIdCategoriaGasto());
        assertEquals("CORTESIA", dto.getCodigo());
        assertEquals("Cortesía", dto.getNombre());
        assertEquals("Cortesía", dto.toString());
        assertTrue(dto.isActivo());

        Path migration = Path.of("src", "main", "resources", "db", "migration", "V27__categoria_gasto_cortesia.sql");
        assertTrue(Files.exists(migration), "Debe existir migración V27 para categoría CORTESIA");
        String sql = Files.readString(migration);
        assertTrue(sql.contains("CORTESIA"));
        assertTrue(sql.contains("Cortesía"));
        assertTrue(sql.contains("ON DUPLICATE KEY UPDATE"));
    }
}
