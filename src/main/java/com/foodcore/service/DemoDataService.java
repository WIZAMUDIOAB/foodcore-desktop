package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.DemoDataDAO;
import com.foodcore.dao.impl.AuditoriaDAOImpl;
import com.foodcore.dao.impl.DemoDataDAOImpl;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.ResumenDemoDTO;
import com.foodcore.model.enums.Permiso;
import com.foodcore.security.ActorContext;
import com.foodcore.security.AutorizacionService;
import com.foodcore.security.SesionManager;
import com.foodcore.security.SesionUsuario;
import com.foodcore.tx.TransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Gestión transaccional de datos de demostración descartables (Sub-Fase E - E3).
 * Carga EXCLUSIVAMENTE el script inmutable embebido en classpath ({@code /db/demo/seed-demo.sql}),
 * exige el permiso {@link Permiso#CONFIG_RED}, delega la persistencia en {@link DemoDataDAO} y
 * centraliza las transacciones ACID en {@link TransactionManager}.
 */
public class DemoDataService {

    public static final String CLASSPATH_SEED_RESOURCE = "/db/demo/seed-demo.sql";
    private static final Logger LOGGER = Logger.getLogger(DemoDataService.class.getName());

    private final DemoDataDAO demoDataDAO;
    private final AuditoriaDAO auditoriaDAO;
    private final AutorizacionService autorizacionService;
    private final TransactionManager transactionManager;
    private final ConnectionSupplier connectionSupplier;

    public record ResumenDemo(int clientes, int productos, int ventas) {
        public int total() {
            return clientes + productos + ventas;
        }
    }

    public DemoDataService() {
        this(
                new DemoDataDAOImpl(),
                new AuditoriaDAOImpl(),
                new AutorizacionService(),
                new JdbcTransactionManager(),
                ConexionBD::getConnection
        );
    }

    public DemoDataService(DemoDataDAO demoDataDAO,
                           AuditoriaDAO auditoriaDAO,
                           AutorizacionService autorizacionService,
                           TransactionManager transactionManager,
                           ConnectionSupplier connectionSupplier) {
        this.demoDataDAO = Objects.requireNonNull(demoDataDAO, "DemoDataDAO requerido");
        this.auditoriaDAO = Objects.requireNonNull(auditoriaDAO, "AuditoriaDAO requerido");
        this.autorizacionService = Objects.requireNonNull(autorizacionService, "AutorizacionService requerido");
        this.transactionManager = Objects.requireNonNull(transactionManager, "TransactionManager requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    public ResumenDemo cargarDatosDemo() throws IOException, SQLException {
        exigirPermisoConfigRed();
        int actorId = resolverUsuarioAuditoria();
        String contenidoSql = leerScriptClasspath();
        List<String> sentencias = parsearSentenciasSql(contenidoSql);

        ResumenDemo resumen;
        try {
            ResumenDemoDTO dto = transactionManager.executeChecked(conn -> {
                if (conn == null) {
                    throw new SQLException("Sin conexión activa a base de datos.");
                }
                demoDataDAO.ejecutarSentenciasSeed(conn, sentencias);
                return demoDataDAO.contarDatosDemo(conn);
            });
            resumen = mapearResumen(dto);
        } catch (NegocioException ex) {
            throw new SQLException("Error transaccional cargando datos demo: " + ex.getMessage(), ex);
        }

        registrarAuditoriaBestEffort(
                actorId,
                "CARGAR_DATOS_DEMO",
                "Datos demo activos: clientes=" + resumen.clientes()
                        + ", productos=" + resumen.productos()
                        + ", ventas=" + resumen.ventas()
        );
        return resumen;
    }

    /**
     * Sobrecarga heredada: rechaza rutas externas en disco para evitar ejecución de SQL arbitrario;
     * únicamente acepta {@code null} (delegando al recurso inmutable en classpath).
     */
    public ResumenDemo cargarDatosDemo(Path scriptPath) throws IOException, SQLException {
        if (scriptPath != null) {
            throw new SecurityException(
                    "Por seguridad solo se permite cargar el script inmutable embebido en classpath ("
                            + CLASSPATH_SEED_RESOURCE + ").");
        }
        return cargarDatosDemo();
    }

    public ResumenDemo cargarDatosDemo(Connection conn) throws IOException, SQLException {
        return cargarDatosDemo(conn, null);
    }

    public ResumenDemo cargarDatosDemo(Connection conn, Path scriptPath) throws IOException, SQLException {
        exigirPermisoConfigRed();
        if (conn == null) {
            throw new SQLException("La conexión SQL es obligatoria.");
        }
        if (scriptPath != null) {
            throw new SecurityException(
                    "Por seguridad solo se permite cargar el script inmutable embebido en classpath ("
                            + CLASSPATH_SEED_RESOURCE + ").");
        }
        int actorId = resolverUsuarioAuditoria();
        String contenidoSql = leerScriptClasspath();
        List<String> sentencias = parsearSentenciasSql(contenidoSql);

        ResumenDemo resumen;
        try {
            ResumenDemoDTO dto = transactionManager.executeInConnection(conn, txConn -> {
                demoDataDAO.ejecutarSentenciasSeed(txConn, sentencias);
                return demoDataDAO.contarDatosDemo(txConn);
            });
            resumen = mapearResumen(dto);
        } catch (NegocioException ex) {
            throw new SQLException("Error transaccional cargando datos demo: " + ex.getMessage(), ex);
        }

        auditoriaDAO.registrarEventoSeguro(
                conn,
                actorId,
                "CARGAR_DATOS_DEMO",
                "DEMO",
                null,
                "Datos demo activos: clientes=" + resumen.clientes()
                        + ", productos=" + resumen.productos()
                        + ", ventas=" + resumen.ventas()
        );
        return resumen;
    }

    public int borrarDatosDemo() throws SQLException {
        exigirPermisoConfigRed();
        int actorId = resolverUsuarioAuditoria();

        int eliminados;
        try {
            eliminados = transactionManager.executeChecked(conn -> {
                if (conn == null) {
                    throw new SQLException("Sin conexión activa a base de datos.");
                }
                return demoDataDAO.borrarRegistrosDemo(conn);
            });
        } catch (NegocioException ex) {
            throw new SQLException("Error transaccional depurando datos demo: " + ex.getMessage(), ex);
        }

        registrarAuditoriaBestEffort(actorId, "BORRAR_DATOS_DEMO", "Registros demo eliminados: " + eliminados);
        return eliminados;
    }

    public int borrarDatosDemo(Connection conn) throws SQLException {
        exigirPermisoConfigRed();
        if (conn == null) {
            throw new SQLException("La conexión SQL es obligatoria.");
        }
        int actorId = resolverUsuarioAuditoria();

        int eliminados;
        try {
            eliminados = transactionManager.executeInConnection(conn, demoDataDAO::borrarRegistrosDemo);
        } catch (NegocioException ex) {
            throw new SQLException("Error transaccional depurando datos demo: " + ex.getMessage(), ex);
        }

        auditoriaDAO.registrarEventoSeguro(
                conn,
                actorId,
                "BORRAR_DATOS_DEMO",
                "DEMO",
                null,
                "Registros demo eliminados: " + eliminados
        );
        return eliminados;
    }

    public ResumenDemo contarDatosDemo() throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                return new ResumenDemo(0, 0, 0);
            }
            return contarDatosDemo(conn);
        }
    }

    public ResumenDemo contarDatosDemo(Connection conn) throws SQLException {
        if (conn == null) {
            return new ResumenDemo(0, 0, 0);
        }
        return mapearResumen(demoDataDAO.contarDatosDemo(conn));
    }

    static List<String> parsearSentenciasSql(String contenido) {
        List<String> sentencias = new ArrayList<>();
        if (contenido == null || contenido.isBlank()) {
            return sentencias;
        }
        StringBuilder limpio = new StringBuilder();
        for (String linea : contenido.split("\\R")) {
            String trimmed = linea.trim();
            if (!trimmed.startsWith("--")) {
                limpio.append(linea).append('\n');
            }
        }
        for (String bloque : limpio.toString().split(";")) {
            String sql = bloque.trim();
            if (!sql.isEmpty()) {
                sentencias.add(sql);
            }
        }
        return sentencias;
    }

    private static ResumenDemo mapearResumen(ResumenDemoDTO dto) {
        if (dto == null) {
            return new ResumenDemo(0, 0, 0);
        }
        return new ResumenDemo(dto.clientes(), dto.productos(), dto.ventas());
    }

    private void registrarAuditoriaBestEffort(int actorId, String accion, String detalle) {
        try (Connection auditConn = connectionSupplier.getConnection()) {
            auditoriaDAO.registrarEventoSeguro(auditConn, actorId, accion, "DEMO", null, detalle);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "No se pudo abrir conexión de auditoría para " + accion, ex);
        }
    }

    private static String leerScriptClasspath() throws IOException {
        try (InputStream is = DemoDataService.class.getResourceAsStream(CLASSPATH_SEED_RESOURCE)) {
            if (is == null) {
                throw new IOException("No se encontró el recurso inmutable de demo en classpath: " + CLASSPATH_SEED_RESOURCE);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void exigirPermisoConfigRed() {
        SesionUsuario sesion = SesionManager.getSesionActiva();
        if (sesion == null) {
            Usuario usr = AuthService.getUsuarioSesionActual();
            if (usr != null && usr.getIdUsuario() > 0 && usr.getNombreRol() != null && !usr.getNombreRol().isBlank()) {
                sesion = autorizacionService.crearSesion(
                        usr.getIdUsuario(), usr.getUsername(), usr.getNombreRol(), "DEMO-DATA");
            }
        }
        try {
            autorizacionService.exigir(sesion, Permiso.CONFIG_RED);
        } catch (NegocioException ex) {
            throw new SecurityException(ex.getMessage(), ex);
        }
    }

    private static int resolverUsuarioAuditoria() {
        return ActorContext.requireSessionUserId("demoData");
    }
}
