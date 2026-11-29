package com.foodcore.service;

import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.CuentaPorCobrarDAO;
import com.foodcore.model.Caja;
import com.foodcore.model.CuentaPorCobrar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias puras para {@link CuentasPorCobrarService} (PR-45 / F-TEST-025).
 */
class CuentasPorCobrarServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                CuentasPorCobrarServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Filtra cuentas con listarTodas para null/TODAS y listarPorEstado para estados específicos")
    void debeFiltrarCuentasSegunParametro() throws Exception {
        AtomicReference<String> ultimoMetodo = new AtomicReference<>();
        AtomicReference<String> ultimoEstado = new AtomicReference<>();

        CuentaPorCobrar c1 = new CuentaPorCobrar();
        c1.setIdCuentaCobrar(1);
        CuentaPorCobrar c2 = new CuentaPorCobrar();
        c2.setIdCuentaCobrar(2);

        CuentaPorCobrarDAO cxcDao = (CuentaPorCobrarDAO) Proxy.newProxyInstance(
                CuentaPorCobrarDAO.class.getClassLoader(),
                new Class<?>[]{CuentaPorCobrarDAO.class},
                (proxy, method, args) -> {
                    ultimoMetodo.set(method.getName());
                    if ("listarTodas".equals(method.getName())) {
                        return List.of(c1, c2);
                    }
                    if ("listarPorEstado".equals(method.getName())) {
                        ultimoEstado.set((String) args[1]);
                        return List.of(c2);
                    }
                    return List.of();
                });

        CajaDAO cajaDao = (CajaDAO) Proxy.newProxyInstance(
                CajaDAO.class.getClassLoader(),
                new Class<?>[]{CajaDAO.class},
                (proxy, method, args) -> Optional.empty());

        CuentasPorCobrarService service = new CuentasPorCobrarService(cxcDao, cajaDao, CuentasPorCobrarServiceUnitTest::dummyConnection);

        assertEquals(2, service.listarPorFiltro(null).size());
        assertEquals("listarTodas", ultimoMetodo.get());

        assertEquals(2, service.listarPorFiltro("TODAS").size());
        assertEquals("listarTodas", ultimoMetodo.get());

        assertEquals(1, service.listarPorFiltro("VENCIDA").size());
        assertEquals("listarPorEstado", ultimoMetodo.get());
        assertEquals("VENCIDA", ultimoEstado.get());
    }

    @Test
    @DisplayName("Retorna idCaja cuando hay caja abierta, null si no existe y maneja fallo SQL con log")
    void debeResolverIdCajaAbiertaOptionalYPropagarFalloDeListado() throws Exception {
        Caja caja = new Caja();
        caja.setIdCaja(42);
        AtomicReference<Optional<Caja>> respuestaCaja = new AtomicReference<>(Optional.of(caja));
        AtomicReference<SQLException> errorSql = new AtomicReference<>();

        CuentaPorCobrarDAO cxcDao = (CuentaPorCobrarDAO) Proxy.newProxyInstance(
                CuentaPorCobrarDAO.class.getClassLoader(),
                new Class<?>[]{CuentaPorCobrarDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("Error leyendo CxC");
                });

        CajaDAO cajaDao = (CajaDAO) Proxy.newProxyInstance(
                CajaDAO.class.getClassLoader(),
                new Class<?>[]{CajaDAO.class},
                (proxy, method, args) -> {
                    if (errorSql.get() != null) {
                        throw errorSql.get();
                    }
                    return respuestaCaja.get();
                });

        CuentasPorCobrarService service = new CuentasPorCobrarService(cxcDao, cajaDao, CuentasPorCobrarServiceUnitTest::dummyConnection);

        assertEquals(42, service.obtenerIdCajaAbiertaOptional());

        respuestaCaja.set(Optional.empty());
        assertNull(service.obtenerIdCajaAbiertaOptional());

        errorSql.set(new SQLException("BD offline"));
        assertNull(service.obtenerIdCajaAbiertaOptional());

        assertThrows(SQLException.class, () -> service.listarPorFiltro("PENDIENTE"));
    }
}
