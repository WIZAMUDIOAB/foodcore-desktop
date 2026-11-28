package com.foodcore.controller;

import com.foodcore.controller.venta.DefaultVentaCarritoHandler;
import com.foodcore.controller.venta.VentaCarritoHandler;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.PromocionDAO;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Pedido;
import com.foodcore.model.Promocion;
import com.foodcore.security.AutorizacionService;
import com.foodcore.service.ImpresoraTermicaService;
import com.foodcore.service.PromocionService;
import com.foodcore.service.ReservasService;
import com.foodcore.service.SalonService;
import com.foodcore.service.VentaService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SalonMesasPromocionesUnitTest {

    @Test
    @DisplayName("Salón y Pre-Cuenta aplican PromocionService de forma consistente con POS")
    void salonYPreCuentaAplicanPromocionesActivas(@TempDir Path tempDir) throws Exception {
        Promocion promo = new Promocion();
        promo.setNombre("20% OFF Orden >= 50");
        promo.setTipoPromocion("PORCENTAJE");
        promo.setAplicaA("TOTAL_ORDEN");
        promo.setValorDescuento(new BigDecimal("20.00"));
        promo.setMontoMinimo(new BigDecimal("50.00"));
        promo.setDiasSemana("LUN,MAR,MIE,JUE,VIE,SAB,DOM");

        PromocionDAO promoDao = (PromocionDAO) Proxy.newProxyInstance(
                PromocionDAO.class.getClassLoader(),
                new Class<?>[]{PromocionDAO.class},
                (p, m, a) -> List.of(promo));
        ProductoDAO productoDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (p, m, a) -> List.of());
        Connection connDummy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);

        PromocionService promoService = new PromocionService(promoDao, productoDao, () -> connDummy) {
            @Override
            public ResultadoEvaluacion evaluarPromociones(List<DetalleVenta> items, BigDecimal subtotalTotal) {
                return super.evaluarPromociones(items, subtotalTotal, DayOfWeek.WEDNESDAY, LocalTime.of(14, 0));
            }
        };

        ImpresoraTermicaService impresora = new ImpresoraTermicaService(
                new AutorizacionService(), tempDir.resolve("tickets.log"));
        SalonMesasController salonCtrl = new SalonMesasController(
                new SalonService(null), new ReservasService(null), impresora, promoService);

        Pedido pedidoMesa = new Pedido();
        pedidoMesa.setIdPedido(101);
        pedidoMesa.setNumeroMesa("04");
        pedidoMesa.setFechaHora(LocalDateTime.of(2026, 11, 28, 14, 0));
        pedidoMesa.setTotal(new BigDecimal("100.00"));

        DetallePedido det1 = new DetallePedido(1, 101, 1, 2, new BigDecimal("50.00"), new BigDecimal("100.00"), "");
        det1.setNombreProducto("Parrilla Mixta");

        SalonMesasController.LiquidacionMesa liq =
                salonCtrl.calcularLiquidacionMesaConPromociones(pedidoMesa, List.of(det1));

        assertEquals(new BigDecimal("100.00"), liq.subtotalBruto());
        assertEquals(new BigDecimal("20.00"), liq.descuentoPromociones());
        assertEquals(new BigDecimal("80.00"), liq.totalNeto());

        Pedido pedidoPreCuenta = new Pedido();
        pedidoPreCuenta.setIdPedido(101);
        pedidoPreCuenta.setNumeroMesa("04");
        pedidoPreCuenta.setFechaHora(LocalDateTime.of(2026, 11, 28, 14, 0));
        pedidoPreCuenta.setTotal(liq.totalNeto());

        List<String> lineas = impresora.formatearLineasPreCuenta(
                pedidoPreCuenta, List.of(det1), liq.descuentoPromociones(), liq.promocionesAplicadas());
        String ticketTexto = String.join("\n", lineas);
        assertTrue(ticketTexto.contains("DESC. PROMOCIONES:"));
        assertTrue(ticketTexto.contains("-S/ 20.00"));
        assertTrue(ticketTexto.contains("S/ 80.00"));

        // Verificar consistencia en POS cuando descuentoManualFijado=false vs ajuste manual autorizado
        DefaultVentaCarritoHandler carritoHandler = new DefaultVentaCarritoHandler(
                promoService, (VentaService) Proxy.newProxyInstance(
                        VentaService.class.getClassLoader(),
                        new Class<?>[]{VentaService.class},
                        (p, m, a) -> null));
        VentaCarritoHandler.ResumenTotalesVenta totalesAuto = carritoHandler.calcularTotales(
                liq.itemsParaFacturar(), BigDecimal.ZERO, false, BigDecimal.ZERO);
        assertEquals(new BigDecimal("20.00"), totalesAuto.descuentoActivo());
        assertEquals(new BigDecimal("80.00"), totalesAuto.totalNeto());

        VentaCarritoHandler.ResumenTotalesVenta totalesManual = carritoHandler.calcularTotales(
                liq.itemsParaFacturar(), new BigDecimal("15.00"), true, BigDecimal.ZERO);
        assertEquals(new BigDecimal("15.00"), totalesManual.descuentoActivo());
        assertEquals(new BigDecimal("85.00"), totalesManual.totalNeto());
    }
}
