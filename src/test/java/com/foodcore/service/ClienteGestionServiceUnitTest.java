package com.foodcore.service;

import com.foodcore.dao.ClienteDAO;
import com.foodcore.model.Cliente;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias puras para {@link ClienteGestionService} (PR-45 / F-TEST-024).
 */
class ClienteGestionServiceUnitTest {

    private static Connection dummyConnection(AtomicBoolean closedFlag) {
        return (Connection) Proxy.newProxyInstance(
                ClienteGestionServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("close".equals(method.getName())) {
                        closedFlag.set(true);
                    }
                    return null;
                });
    }

    @Test
    @DisplayName("Ejecuta operaciones CRUD completas y cierra conexión en cada llamada")
    void debeEjecutarCrudClientesYCerrarConexiones() throws Exception {
        List<Cliente> almacen = new ArrayList<>();
        Cliente existente = new Cliente();
        existente.setIdCliente(1);
        existente.setNombreCompleto("Ana Gómez");
        existente.setNumeroDocumento("44556677");
        existente.setActivo(true);
        almacen.add(existente);

        AtomicInteger estadoCambiado = new AtomicInteger(-1);
        AtomicBoolean cerrado = new AtomicBoolean(false);

        ClienteDAO dao = (ClienteDAO) Proxy.newProxyInstance(
                ClienteDAO.class.getClassLoader(),
                new Class<?>[]{ClienteDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodos" -> List.copyOf(almacen);
                    case "insertar" -> {
                        Cliente nuevo = (Cliente) args[1];
                        nuevo.setIdCliente(2);
                        almacen.add(nuevo);
                        yield 2;
                    }
                    case "actualizar" -> {
                        Cliente mod = (Cliente) args[1];
                        almacen.set(0, mod);
                        yield true;
                    }
                    case "cambiarEstado" -> {
                        estadoCambiado.set((Integer) args[1]);
                        yield true;
                    }
                    case "buscarPorDniOTelefono" -> {
                        String crit = (String) args[1];
                        yield almacen.stream()
                                .filter(c -> crit.equals(c.getNumeroDocumento()))
                                .findFirst();
                    }
                    default -> null;
                });

        ClienteGestionService service = new ClienteGestionService(dao, () -> dummyConnection(cerrado));

        assertEquals(1, service.listarTodos().size());
        assertTrue(cerrado.getAndSet(false));

        Cliente nuevo = new Cliente();
        nuevo.setNombreCompleto("Carlos Ruiz");
        nuevo.setNumeroDocumento("77889900");
        service.insertarCliente(nuevo);
        assertEquals(2, service.listarTodos().size());

        existente.setNombreCompleto("Ana Gómez Actualizada");
        service.actualizarCliente(existente);
        assertEquals("Ana Gómez Actualizada", service.listarTodos().get(0).getNombreCompleto());

        service.cambiarEstado(2, false);
        assertEquals(2, estadoCambiado.get());

        Optional<Cliente> encontrado = service.buscarPorDniOTelefono("77889900");
        assertTrue(encontrado.isPresent());
        assertEquals("Carlos Ruiz", encontrado.get().getNombreCompleto());
        assertTrue(service.buscarPorDniOTelefono("00000000").isEmpty());
    }

    @Test
    @DisplayName("Propaga SQLException cuando el DAO o el proveedor de conexión fallan")
    void debePropagarErrorSqlSinOcultarlo() {
        ClienteDAO dao = (ClienteDAO) Proxy.newProxyInstance(
                ClienteDAO.class.getClassLoader(),
                new Class<?>[]{ClienteDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("DNI duplicado");
                });
        AtomicBoolean cerrado = new AtomicBoolean(false);
        ClienteGestionService service = new ClienteGestionService(dao, () -> dummyConnection(cerrado));

        assertThrows(SQLException.class, () -> service.insertarCliente(new Cliente()));
        assertTrue(cerrado.get(), "La conexión debe cerrarse incluso ante excepción");
    }
}
