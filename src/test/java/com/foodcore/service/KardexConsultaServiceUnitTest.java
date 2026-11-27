package com.foodcore.service;

import com.foodcore.dao.KardexDAO;
import com.foodcore.model.dto.KardexMovimientoVistaDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KardexConsultaServiceUnitTest {

    @AfterEach
    void restaurarPropiedadDemo() {
        System.clearProperty("foodcore.demoFallback");
    }

    @Test
    @DisplayName("Mapea movimientos y etiquetas SALIDA_VENTA/ENTRADA_COMPRA vía KardexDAO sin fallback demo por defecto")
    void mapeaMovimientosYSinDemoEnProduccion() {
        System.clearProperty("foodcore.demoFallback");

        KardexDAO daoStub = new KardexDAO() {
            @Override
            public List<String> listarNombresInsumos(Connection conn) {
                return List.of("Papa Amarilla", "Queso");
            }

            @Override
            public List<KardexMovimientoVistaDTO> listarMovimientosRecientes(Connection conn, int limite) {
                return List.of(
                        new KardexMovimientoVistaDTO(
                                LocalDateTime.of(2026, 11, 22, 18, 5),
                                "SALIDA", "VENTA", "Papa Amarilla", "KG",
                                new BigDecimal("-2.5000"), new BigDecimal("17.5000"), "cajero"),
                        new KardexMovimientoVistaDTO(
                                LocalDateTime.of(2026, 11, 22, 19, 10),
                                "ENTRADA", "COMPRA", "Queso", "UNIDAD",
                                new BigDecimal("10.0000"), new BigDecimal("40.0000"), "admin")
                );
            }
        };

        Connection connStub = crearConexionDummy();
        KardexConsultaService service = new KardexConsultaService(daoStub, () -> connStub);
        KardexConsultaService.KardexCargaData data = service.consultarMovimientosKardex();

        assertEquals(List.of("Todos los insumos", "Papa Amarilla", "Queso"), data.insumos());
        assertEquals(2, data.filas().size());
        assertEquals("SALIDA_VENTA", data.filas().get(0).tipo());
        assertEquals("ENTRADA_COMPRA", data.filas().get(1).tipo());
        assertEquals("2026-11-22 18:05", data.filas().get(0).fecha());

        // BD vacía en modo producción no inventa datos demo
        KardexDAO daoVacio = new KardexDAO() {
            @Override
            public List<String> listarNombresInsumos(Connection conn) {
                return List.of();
            }

            @Override
            public List<KardexMovimientoVistaDTO> listarMovimientosRecientes(Connection conn, int limite) {
                return List.of();
            }
        };
        KardexConsultaService serviceVacio = new KardexConsultaService(daoVacio, () -> connStub);
        assertTrue(serviceVacio.consultarMovimientosKardex().filas().isEmpty());
    }

    @Test
    @DisplayName("Ante error SQL propaga IllegalStateException en producción y habilita demo solo con foodcore.demoFallback=true")
    void errorSqlPropagaEnProduccionYDemosSoloConPropiedad() {
        KardexDAO daoFalla = new KardexDAO() {
            @Override
            public List<String> listarNombresInsumos(Connection conn) throws SQLException {
                throw new SQLException("BD no disponible", "08001", 2002);
            }

            @Override
            public List<KardexMovimientoVistaDTO> listarMovimientosRecientes(Connection conn, int limite) {
                return List.of();
            }
        };
        Connection connStub = crearConexionDummy();
        KardexConsultaService service = new KardexConsultaService(daoFalla, () -> connStub);

        System.clearProperty("foodcore.demoFallback");
        assertThrows(IllegalStateException.class, service::consultarMovimientosKardex);

        System.setProperty("foodcore.demoFallback", "true");
        KardexConsultaService.KardexCargaData demo = service.consultarMovimientosKardex();
        assertFalse(demo.filas().isEmpty());
        assertTrue(demo.insumos().size() > 1);
    }

    private static Connection crearConexionDummy() {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> {
                    if (m.getReturnType() == boolean.class) {
                        return false;
                    }
                    if (m.getReturnType() == int.class) {
                        return 0;
                    }
                    return null;
                }
        );
    }
}
