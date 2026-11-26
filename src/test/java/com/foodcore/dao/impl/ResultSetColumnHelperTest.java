package com.foodcore.dao.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de {@link ResultSetColumnHelper}: lectura segura de columnas opcionales
 * y propagación explícita de {@link SQLException} reales (PR-05).
 */
class ResultSetColumnHelperTest {

    @Test
    @DisplayName("Lee columnas presentes por nombre/etiqueta y retorna null cuando la columna está ausente")
    void leeColumnasPresentesYAusentesSinOcultarErrores() throws SQLException {
        Timestamp ahora = Timestamp.valueOf(LocalDateTime.of(2026, 5, 10, 14, 30));
        ResultSetMetaData meta = (ResultSetMetaData) Proxy.newProxyInstance(
                ResultSetMetaData.class.getClassLoader(),
                new Class<?>[]{ResultSetMetaData.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getColumnCount" -> 4;
                    case "getColumnLabel", "getColumnName" -> switch ((int) args[0]) {
                        case 1 -> "numero_mesa";
                        case 2 -> "prioridad";
                        case 3 -> "enviado_en";
                        case 4 -> "descuento";
                        default -> "";
                    };
                    default -> null;
                });

        ResultSet rs = (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMetaData" -> meta;
                    case "getString" -> "05";
                    case "getInt" -> 2;
                    case "wasNull" -> false;
                    case "getTimestamp" -> ahora;
                    case "getBigDecimal" -> new BigDecimal("19.99");
                    default -> null;
                });

        assertTrue(ResultSetColumnHelper.hasColumn(rs, "NUMERO_MESA"));
        assertFalse(ResultSetColumnHelper.hasColumn(rs, "columna_inexistente"));

        assertEquals("05", ResultSetColumnHelper.getStringIfPresent(rs, "numero_mesa"));
        assertEquals(2, ResultSetColumnHelper.getIntIfPresent(rs, "prioridad"));
        assertEquals(ahora.toLocalDateTime(), ResultSetColumnHelper.getLocalDateTimeIfPresent(rs, "enviado_en"));
        assertEquals(new BigDecimal("19.99"), ResultSetColumnHelper.getBigDecimalIfPresent(rs, "descuento"));

        assertNull(ResultSetColumnHelper.getStringIfPresent(rs, "estado_cocina"));
        assertNull(ResultSetColumnHelper.getIntIfPresent(rs, "id_combo"));
        assertNull(ResultSetColumnHelper.getLocalDateTimeIfPresent(rs, "listo_en"));
        assertNull(ResultSetColumnHelper.getBigDecimalIfPresent(rs, "descuento_puntos"));
    }

    @Test
    @DisplayName("Propaga SQLException real al leer metadatos o valores sin tragar el fallo")
    void propagaSqlExceptionReal() {
        ResultSetMetaData meta = (ResultSetMetaData) Proxy.newProxyInstance(
                ResultSetMetaData.class.getClassLoader(),
                new Class<?>[]{ResultSetMetaData.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getColumnCount" -> 1;
                    case "getColumnLabel", "getColumnName" -> "descuento";
                    default -> null;
                });

        ResultSet brokenRs = (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMetaData" -> meta;
                    case "getBigDecimal" -> throw new SQLException("Error de lectura real JDBC", "08006");
                    default -> null;
                });

        SQLException ex = assertThrows(SQLException.class,
                () -> ResultSetColumnHelper.getBigDecimalIfPresent(brokenRs, "descuento"));
        assertEquals("08006", ex.getSQLState());
    }
}
