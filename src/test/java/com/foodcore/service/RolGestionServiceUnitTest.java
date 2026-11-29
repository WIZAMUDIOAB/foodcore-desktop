package com.foodcore.service;

import com.foodcore.dao.RolDAO;
import com.foodcore.model.Rol;
import com.foodcore.model.enums.Permiso;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de propagación explícita de errores y operaciones RBAC en {@link RolGestionService}.
 */
class RolGestionServiceUnitTest {

    @Test
    @DisplayName("listarTodos, obtenerPermisosPorRol, actualizarPermisosRol y crearRol delegan en RolDAO")
    void operacionesHappyPathDeleganEnDao() throws Exception {
        Rol admin = new Rol(1, "ADMIN", "Control total", true);
        AtomicInteger actualizaciones = new AtomicInteger();
        AtomicInteger creaciones = new AtomicInteger();

        RolDAO rolDao = (RolDAO) Proxy.newProxyInstance(
                RolDAO.class.getClassLoader(),
                new Class<?>[]{RolDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "listarTodos" -> List.of(admin);
                    case "obtenerPermisosPorRol" -> EnumSet.of(Permiso.VENTA_COBRAR, Permiso.CAJA_CIERRE);
                    case "actualizarPermisosRol" -> {
                        actualizaciones.incrementAndGet();
                        yield null;
                    }
                    case "crearRol" -> {
                        creaciones.incrementAndGet();
                        yield 1;
                    }
                    default -> valorPorDefecto(m.getReturnType());
                });

        RolGestionService svc = new RolGestionService(rolDao, () -> crearConexionMock());
        assertEquals(1, svc.listarTodos().size());
        Set<Permiso> perms = svc.obtenerPermisosPorRol("ADMIN");
        assertTrue(perms.contains(Permiso.VENTA_COBRAR));
        svc.actualizarPermisosRol("ADMIN", perms);
        svc.crearRol("SUP", "Supervisor", "Turno tarde");
        assertEquals(1, actualizaciones.get());
        assertEquals(1, creaciones.get());
    }

    @Test
    @DisplayName("listarTodos y obtenerPermisosPorRol registran WARNING y propagan IllegalStateException ante error BD")
    void listarYObtenerPermisosPropaganErrorSql() {
        RolDAO rolDaoError = (RolDAO) Proxy.newProxyInstance(
                RolDAO.class.getClassLoader(),
                new Class<?>[]{RolDAO.class},
                (p, m, a) -> {
                    throw new SQLException("Fallo BD leyendo roles", "42S02", 1146);
                });

        RolGestionService svc = new RolGestionService(rolDaoError, () -> crearConexionMock());
        Logger logger = Logger.getLogger(RolGestionService.class.getName());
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
            assertThrows(IllegalStateException.class, svc::listarTodos);
            assertThrows(IllegalStateException.class, () -> svc.obtenerPermisosPorRol("ADMIN"));
            assertTrue(warnings.size() >= 2);
        } finally {
            logger.removeHandler(handler);
        }
    }

    private static Object valorPorDefecto(Class<?> returnType) {
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == boolean.class) {
            return false;
        }
        return null;
    }

    private static Connection crearConexionMock() {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> "isClosed".equals(m.getName()) ? false : null);
    }
}
