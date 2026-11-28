package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.ClienteDAO;
import com.foodcore.dao.ComboDAO;
import com.foodcore.dao.CuentaPorCobrarDAO;
import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.PedidoDAO;
import com.foodcore.dao.VentaDAO;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Venta;
import com.foodcore.model.dto.ResultadoReimpresion;
import com.foodcore.security.AutorizacionService;
import com.foodcore.security.SesionUsuario;
import com.foodcore.service.impl.VentaServiceImpl;
import com.foodcore.tx.TransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReimprimirComprobanteUnitTest {

    @Test
    @DisplayName("Reconstruye comprobante histórico con marca DUPLICADO, descuentos/IGV y auditoría")
    void reimprimeComprobanteCompletoYRegistraAuditoria() throws Exception {
        Venta venta = new Venta(15, 4, 1, 2, null,
                new BigDecimal("42.37"), new BigDecimal("7.63"), new BigDecimal("50.00"),
                "TARJETA", new BigDecimal("50.00"), BigDecimal.ZERO);
        venta.setEstado("COMPLETADA");
        venta.setDescuento(new BigDecimal("5.00"));
        venta.setFechaHora(LocalDateTime.of(2026, 6, 15, 14, 30));

        DetalleVenta det1 = new DetalleVenta(1, 15, 10, "Ceviche Clásico", 1,
                new BigDecimal("35.00"), new BigDecimal("35.00"));
        DetalleVenta det2 = new DetalleVenta(2, 15, 11, "Chicha Morada 1L", 1,
                new BigDecimal("20.00"), new BigDecimal("20.00"));
        ComprobantePago comp = new ComprobantePago(9, 15, "BOLETA", "B001", "000123", new BigDecimal("50.00"));

        AtomicReference<String> accionAuditada = new AtomicReference<>();
        AtomicReference<String> entidadAuditada = new AtomicReference<>();

        Connection connStub = proxyNoop(Connection.class);
        TransactionManager txStub = new TransactionManager() {
            @Override
            public <T> T execute(java.util.function.Function<Connection, T> work) {
                return work.apply(connStub);
            }

            @Override
            public void executeVoid(java.util.function.Consumer<Connection> work) {
                work.accept(connStub);
            }

            @Override
            public <T> T executeChecked(CheckedWork<T> work) throws NegocioException, java.sql.SQLException {
                return work.apply(connStub);
            }

            @Override
            public void executeVoidChecked(CheckedVoidWork work) throws NegocioException, java.sql.SQLException {
                work.accept(connStub);
            }
        };

        VentaDAO ventaDaoStub = (VentaDAO) Proxy.newProxyInstance(
                VentaDAO.class.getClassLoader(),
                new Class<?>[]{VentaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "buscarVentaPorId" -> Optional.of(venta);
                    case "listarDetallesPorVenta" -> List.of(det1, det2);
                    case "buscarComprobantePorVenta" -> Optional.of(comp);
                    default -> null;
                }
        );

        AuditoriaDAO auditoriaStub = (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (proxy, method, args) -> {
                    if ("registrarEventoSeguro".equals(method.getName()) || "registrarEvento".equals(method.getName())) {
                        accionAuditada.set((String) args[2]);
                        entidadAuditada.set((String) args[3]);
                    }
                    return null;
                }
        );

        AutorizacionService authService = new AutorizacionService();
        SesionUsuario sesion = authService.crearSesion(2, "admin", "ADMIN", "POS-HISTORIAL");
        ImpresoraTermicaService impresora = new ImpresoraTermicaService(authService, null) {
            @Override
            public boolean emitirTicket(Venta v, List<DetalleVenta> dets, ComprobantePago c,
                                        boolean esReimpresion, SesionUsuario s) {
                return false;
            }
        };

        VentaServiceImpl service = new VentaServiceImpl(
                txStub, ventaDaoStub,
                proxyNoop(CajaDAO.class),
                proxyNoop(InsumoDAO.class),
                proxyNoop(PedidoDAO.class),
                proxyNoop(ComboDAO.class),
                proxyNoop(ClienteDAO.class),
                proxyNoop(CuentaPorCobrarDAO.class),
                auditoriaStub,
                authService,
                new FidelizacionService(),
                new CierreContableService(),
                new SupervisorAutorizacionService());

        ResultadoReimpresion res = service.reimprimirComprobante(15, sesion, impresora);
        assertFalse(res.impresoFisico());
        String texto = String.join("\n", res.lineasTicket());
        assertTrue(texto.contains("REIMPRESION AUTORIZADA"));
        assertTrue(texto.contains("*** REIMPRESIÓN / DUPLICADO ***"));
        assertTrue(texto.contains("Ceviche"));
        assertTrue(texto.contains("DESCUENTO:"));
        assertTrue(texto.contains("I.G.V. (18%):"));
        assertTrue(texto.contains("TOTAL A PAGAR:"));
        assertEquals("REIMPRIMIR_COMPROBANTE", accionAuditada.get());
        assertEquals("venta#15", entidadAuditada.get());

        venta.setEstado("ANULADA");
        assertThrows(NegocioException.class, () -> service.reimprimirComprobante(15, sesion, impresora));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxyNoop(Class<T> iface) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (proxy, method, args) -> null
        );
    }
}
