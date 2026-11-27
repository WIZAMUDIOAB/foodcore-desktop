package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.DemoDataDAO;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.ResumenDemoDTO;
import com.foodcore.security.AutorizacionService;
import com.foodcore.tx.impl.JdbcTransactionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoDataServiceUnitTest {

    @AfterEach
    void limpiarSesion() {
        AuthService.logout();
    }

    @Test
    @DisplayName("Exige permiso CONFIG_RED y bloquea rutas externas en disco")
    void exigePermisoYBloqueaRutaExterna() {
        ConnectionTracker tracker = crearConexionMock(true);
        DemoDataService service = crearService(tracker, false, false);

        assertThrows(SecurityException.class, service::cargarDatosDemo);

        Usuario mozo = new Usuario(9, 9, 3, "mozo9", "hash", true);
        mozo.setNombreRol("MOZO");
        AuthService.setUsuarioSesionActual(mozo);
        assertThrows(SecurityException.class, () -> service.borrarDatosDemo(tracker.proxy));

        Usuario admin = new Usuario(7, 7, 1, "admin7", "hash", true);
        admin.setNombreRol("ADMIN");
        AuthService.setUsuarioSesionActual(admin);
        assertThrows(SecurityException.class, () -> service.cargarDatosDemo(Path.of("externo.sql")));
        assertThrows(SecurityException.class, () -> service.cargarDatosDemo(tracker.proxy, Path.of("externo.sql")));
    }

    @Test
    @DisplayName("cargarDatosDemo y borrarDatosDemo gestionan TX en TransactionManager y auditan actor de sesión")
    void cargaYBorradoTransaccionalYAuditoriaActorReal() throws Exception {
        Usuario admin = new Usuario(42, 42, 1, "admin42", "hash", true);
        admin.setNombreRol("ADMIN");
        AuthService.setUsuarioSesionActual(admin);

        ConnectionTracker tracker = crearConexionMock(true);
        List<Integer> actoresAuditados = new ArrayList<>();
        List<String> accionesAuditadas = new ArrayList<>();
        AtomicInteger sentenciasEjecutadas = new AtomicInteger();

        DemoDataDAO daoStub = new DemoDataDAO() {
            @Override
            public void ejecutarSentenciasSeed(Connection conn, List<String> sentencias) {
                sentenciasEjecutadas.addAndGet(sentencias.size());
            }

            @Override
            public int borrarRegistrosDemo(Connection conn) {
                return 11;
            }

            @Override
            public ResumenDemoDTO contarDatosDemo(Connection conn) {
                return new ResumenDemoDTO(3, 5, 2);
            }
        };

        AuditoriaDAO auditoriaStub = crearAuditoriaStub(actoresAuditados, accionesAuditadas);
        DemoDataService service = new DemoDataService(
                daoStub,
                auditoriaStub,
                new AutorizacionService(),
                new JdbcTransactionManager(() -> tracker.proxy),
                () -> tracker.proxy
        );

        DemoDataService.ResumenDemo resumen = service.cargarDatosDemo();
        assertEquals(10, resumen.total());
        assertTrue(sentenciasEjecutadas.get() > 0);
        assertEquals(1, tracker.commits.get());
        assertEquals(0, tracker.rollbacks.get());

        // Sobre conexión externa debe confirmar TX pero NO cerrarla
        ConnectionTracker connExterna = crearConexionMock(false);
        int borrados = service.borrarDatosDemo(connExterna.proxy);
        assertEquals(11, borrados);
        assertEquals(1, connExterna.commits.get());
        assertFalse(connExterna.closed.get());
        assertEquals(List.of(false, false), connExterna.autoCommitHistory);

        assertEquals(List.of(42, 42), actoresAuditados);
        assertEquals(List.of("CARGAR_DATOS_DEMO", "BORRAR_DATOS_DEMO"), accionesAuditadas);
    }

    @Test
    @DisplayName("Fallo en borrado demo ejecuta rollback, restaura autoCommit y propaga SQLException")
    void falloEjecutaRollbackSinCerrarConexionExterna() {
        Usuario admin = new Usuario(15, 15, 1, "admin15", "hash", true);
        admin.setNombreRol("ADMIN");
        AuthService.setUsuarioSesionActual(admin);

        ConnectionTracker tracker = crearConexionMock(true);
        DemoDataService service = crearService(tracker, true, false);

        assertThrows(SQLException.class, () -> service.borrarDatosDemo(tracker.proxy));
        assertEquals(0, tracker.commits.get());
        assertEquals(1, tracker.rollbacks.get());
        assertFalse(tracker.closed.get());
        assertEquals(List.of(false, true), tracker.autoCommitHistory);
    }

    private static DemoDataService crearService(ConnectionTracker tracker, boolean failDelete, boolean failSeed) {
        DemoDataDAO dao = new DemoDataDAO() {
            @Override
            public void ejecutarSentenciasSeed(Connection conn, List<String> sentencias) throws SQLException {
                if (failSeed) {
                    throw new SQLException("Error seed", "42000", 1064);
                }
            }

            @Override
            public int borrarRegistrosDemo(Connection conn) throws SQLException {
                if (failDelete) {
                    throw new SQLException("Error delete", "23000", 1451);
                }
                return 0;
            }

            @Override
            public ResumenDemoDTO contarDatosDemo(Connection conn) {
                return new ResumenDemoDTO(0, 0, 0);
            }
        };
        return new DemoDataService(
                dao,
                crearAuditoriaStub(new ArrayList<>(), new ArrayList<>()),
                new AutorizacionService(),
                new JdbcTransactionManager(() -> tracker.proxy),
                () -> tracker.proxy
        );
    }

    private static AuditoriaDAO crearAuditoriaStub(List<Integer> actores, List<String> acciones) {
        return (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (proxy, method, args) -> {
                    if ("registrarEvento".equals(method.getName()) || "registrarEventoSeguro".equals(method.getName())) {
                        actores.add((Integer) args[1]);
                        acciones.add((String) args[2]);
                        return null;
                    }
                    return method.getReturnType() == int.class ? 0 : null;
                }
        );
    }

    private static ConnectionTracker crearConexionMock(boolean initialAutoCommit) {
        ConnectionTracker tracker = new ConnectionTracker(initialAutoCommit);
        tracker.proxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> tracker.autoCommit;
                    case "setAutoCommit" -> {
                        boolean v = (Boolean) args[0];
                        tracker.autoCommit = v;
                        tracker.autoCommitHistory.add(v);
                        yield null;
                    }
                    case "commit" -> {
                        tracker.commits.incrementAndGet();
                        yield null;
                    }
                    case "rollback" -> {
                        tracker.rollbacks.incrementAndGet();
                        yield null;
                    }
                    case "close" -> {
                        tracker.closed.set(true);
                        yield null;
                    }
                    case "isClosed" -> tracker.closed.get();
                    default -> method.getReturnType() == boolean.class ? false : null;
                }
        );
        return tracker;
    }

    private static final class ConnectionTracker {
        private final AtomicInteger commits = new AtomicInteger();
        private final AtomicInteger rollbacks = new AtomicInteger();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final List<Boolean> autoCommitHistory = new ArrayList<>();
        private boolean autoCommit;
        private Connection proxy;

        private ConnectionTracker(boolean initialAutoCommit) {
            this.autoCommit = initialAutoCommit;
        }
    }
}
