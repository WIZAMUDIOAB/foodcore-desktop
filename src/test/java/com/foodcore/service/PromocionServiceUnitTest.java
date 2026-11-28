package com.foodcore.service;

import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.PromocionDAO;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Producto;
import com.foodcore.model.Promocion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de evaluación de promociones, mapa producto-categoría sin fallback demo
 * y propagación de errores en {@link PromocionService}.
 */
class PromocionServiceUnitTest {

    @Test
    @DisplayName("evaluarPromociones aplica PORCENTAJE por CATEGORIA consultando ProductoDAO inyectado y buscarPorCodigo")
    void evaluarPorCategoriaYBuscarPorCodigo() {
        Promocion promoCat = new Promocion();
        promoCat.setNombre("10% Bebidas");
        promoCat.setTipoPromocion("PORCENTAJE");
        promoCat.setAplicaA("CATEGORIA");
        promoCat.setIdCategoriaAplica(7);
        promoCat.setValorDescuento(new BigDecimal("10.00"));

        Promocion promo2x1 = new Promocion();
        promo2x1.setNombre("2x1 Burger");
        promo2x1.setTipoPromocion("DOS_POR_UNO");
        promo2x1.setIdProductoAplica(1);

        Producto prod = new Producto();
        prod.setIdProducto(10);
        prod.setIdCategoria(7);

        PromocionDAO promoDao = (PromocionDAO) Proxy.newProxyInstance(
                PromocionDAO.class.getClassLoader(),
                new Class<?>[]{PromocionDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "listarActivas" -> List.of(promoCat, promo2x1);
                    case "buscarPorCodigo" -> Optional.of(promoCat);
                    default -> List.of();
                });
        ProductoDAO productoDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (p, m, a) -> "listarTodos".equals(m.getName()) ? List.of(prod) : List.of());

        PromocionService svc = new PromocionService(promoDao, productoDao, () -> crearConexionMock());

        assertTrue(svc.buscarPorCodigo("BEB10").isPresent());
        DetalleVenta dCat = new DetalleVenta(0, 0, 10, "Limonada", 2,
                new BigDecimal("10.00"), new BigDecimal("20.00"));
        DetalleVenta dBurger = new DetalleVenta(0, 0, 1, "Burger", 2,
                new BigDecimal("25.00"), new BigDecimal("50.00"));
        PromocionService.ResultadoEvaluacion res = svc.evaluarPromociones(
                List.of(dCat, dBurger), new BigDecimal("70.00"), DayOfWeek.MONDAY, LocalTime.of(13, 0));

        assertTrue(res.tieneDescuento());
        assertEquals(0, new BigDecimal("27.00").compareTo(res.getDescuentoTotal()));
        assertEquals(0, new BigDecimal("43.00").compareTo(res.getTotalFinal()));

        // Con ProductoDAO sin producto #1 no aplica categoría falsa 1->1 cuando demoFallback está desactivado
        Promocion promoCatFalsa = new Promocion();
        promoCatFalsa.setNombre("No Demo");
        promoCatFalsa.setTipoPromocion("PORCENTAJE");
        promoCatFalsa.setAplicaA("CATEGORIA");
        promoCatFalsa.setIdCategoriaAplica(1);
        promoCatFalsa.setValorDescuento(new BigDecimal("50.00"));
        PromocionDAO daoFalsa = (PromocionDAO) Proxy.newProxyInstance(
                PromocionDAO.class.getClassLoader(),
                new Class<?>[]{PromocionDAO.class},
                (p, m, a) -> List.of(promoCatFalsa));
        PromocionService svcSinDemo = new PromocionService(daoFalsa, productoDao, () -> crearConexionMock());
        assertFalse(svcSinDemo.evaluarPromociones(
                List.of(dBurger), new BigDecimal("50.00"), DayOfWeek.MONDAY, LocalTime.of(13, 0)).tieneDescuento());
    }

    @Test
    @DisplayName("buscarPorCodigo y obtenerMapaProductoCategoria propagan IllegalStateException y registran WARNING ante SQLException")
    void buscarPorCodigoYMapeoPropaganErrorSql() {
        Promocion promoCat = new Promocion();
        promoCat.setNombre("Cat");
        promoCat.setTipoPromocion("PORCENTAJE");
        promoCat.setAplicaA("CATEGORIA");
        promoCat.setIdCategoriaAplica(1);
        promoCat.setValorDescuento(new BigDecimal("10.00"));

        PromocionDAO promoDao = (PromocionDAO) Proxy.newProxyInstance(
                PromocionDAO.class.getClassLoader(),
                new Class<?>[]{PromocionDAO.class},
                (p, m, a) -> {
                    if ("listarActivas".equals(m.getName())) {
                        return List.of(promoCat);
                    }
                    throw new SQLException("Error buscando promoción", "08001", 2002);
                });
        ProductoDAO productoDaoError = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (p, m, a) -> {
                    throw new SQLException("Error listando productos", "08001", 2002);
                });

        PromocionService svc = new PromocionService(promoDao, productoDaoError, () -> crearConexionMock());
        Logger logger = Logger.getLogger(PromocionService.class.getName());
        List<LogRecord> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record != null && record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            assertThrows(IllegalStateException.class, () -> svc.buscarPorCodigo("X"));
            DetalleVenta dv = new DetalleVenta(0, 0, 1, "P", 1, new BigDecimal("10.00"), new BigDecimal("10.00"));
            assertThrows(IllegalStateException.class, () -> svc.evaluarPromociones(
                    List.of(dv), new BigDecimal("10.00"), DayOfWeek.MONDAY, LocalTime.of(12, 0)));
            assertTrue(warnings.size() >= 2);
        } finally {
            logger.removeHandler(handler);
        }
    }

    @Test
    @DisplayName("Bloquea creación, actualización y activación de promociones con valor_descuento <= 0 en porcentaje/monto fijo")
    void bloqueaPromocionesConDescuentoCeroONegativo() {
        Promocion promoCeroPct = new Promocion();
        promoCeroPct.setIdPromocion(55);
        promoCeroPct.setNombre("Regla Muerta 0%");
        promoCeroPct.setTipoPromocion("PORCENTAJE");
        promoCeroPct.setValorDescuento(new BigDecimal("0.00"));
        promoCeroPct.setAplicaA("TOTAL_ORDEN");

        Promocion promoCeroFijo = new Promocion();
        promoCeroFijo.setIdPromocion(56);
        promoCeroFijo.setNombre("Regla Muerta S/ 0");
        promoCeroFijo.setTipoPromocion("MONTO_FIJO");
        promoCeroFijo.setValorDescuento(BigDecimal.ZERO);
        promoCeroFijo.setAplicaA("TOTAL_ORDEN");

        Promocion promo2x1 = new Promocion();
        promo2x1.setIdPromocion(57);
        promo2x1.setNombre("2x1 Valido");
        promo2x1.setTipoPromocion("DOS_POR_UNO");
        promo2x1.setValorDescuento(BigDecimal.ZERO);
        promo2x1.setAplicaA("PRODUCTO");
        promo2x1.setIdProductoAplica(1);

        PromocionDAO dao = (PromocionDAO) Proxy.newProxyInstance(
                PromocionDAO.class.getClassLoader(),
                new Class<?>[]{PromocionDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "buscarPorId" -> ((Integer) a[1]) == 55
                            ? Optional.of(promoCeroPct)
                            : Optional.of(promo2x1);
                    case "listarActivas" -> List.of(promoCeroPct, promoCeroFijo);
                    case "crear" -> 99;
                    case "actualizar", "cambiarEstado" -> true;
                    default -> List.of();
                });
        ProductoDAO productoDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (p, m, a) -> List.of());

        PromocionService svc = new PromocionService(dao, productoDao, PromocionServiceUnitTest::crearConexionMock);

        assertThrows(IllegalArgumentException.class, () -> svc.crearPromocion(promoCeroPct));
        assertThrows(IllegalArgumentException.class, () -> svc.actualizarPromocion(promoCeroFijo));
        assertThrows(IllegalArgumentException.class, () -> svc.cambiarEstado(55, true));
        // Desactivar una regla muerta heredada sigue permitido
        assertTrue(svc.cambiarEstado(55, false));

        // Porcentaje > 100 también rechazado
        Promocion promoOver100 = new Promocion();
        promoOver100.setNombre("150%");
        promoOver100.setTipoPromocion("PORCENTAJE");
        promoOver100.setValorDescuento(new BigDecimal("150.00"));
        assertThrows(IllegalArgumentException.class, () -> svc.crearPromocion(promoOver100));

        // 2x1 con valor 0 sí es válido
        assertEquals(99, svc.crearPromocion(promo2x1));
        assertTrue(svc.cambiarEstado(57, true));

        // Evaluar promociones ignora reglas heredadas con valor 0
        DetalleVenta dv = new DetalleVenta(0, 0, 1, "P", 2, new BigDecimal("25.00"), new BigDecimal("50.00"));
        PromocionService.ResultadoEvaluacion res = svc.evaluarPromociones(
                List.of(dv), new BigDecimal("50.00"), DayOfWeek.MONDAY, LocalTime.of(12, 0));
        assertFalse(res.tieneDescuento());
        assertEquals(0, new BigDecimal("50.00").compareTo(res.getTotalFinal()));
    }

    private static Connection crearConexionMock() {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);
    }
}
