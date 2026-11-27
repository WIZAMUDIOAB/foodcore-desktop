package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.UsuarioDAO;
import com.foodcore.dao.impl.AuditoriaDAOImpl;
import com.foodcore.dao.impl.UsuarioDAOImpl;
import com.foodcore.exception.CodigoError;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.UsuarioResumenDTO;
import com.foodcore.model.enums.Permiso;
import com.foodcore.security.ActorContext;
import com.foodcore.security.AutorizacionService;
import com.foodcore.security.EncriptadorPassword;
import com.foodcore.security.SesionManager;
import com.foodcore.security.SesionUsuario;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Servicio de negocio para Administración de Usuarios (SPEC-FOODCORE-v1.2 §2.4):
 * listado, alta/actualización, reseteo de contraseña forzando
 * {@code cambio_password_requerido = 1}, configuración de PIN de tablet (solo hash BCrypt)
 * y activación/desactivación de 2FA TOTP con auditoría inmutable.
 *
 * <p>Toda operación exige el permiso {@link Permiso#USUARIO_GESTIONAR} en modo fail-closed
 * mediante {@link #exigirPermisoGestionUsuarios()}.</p>
 */
public class UsuarioGestionService {

    private static final Logger LOGGER = Logger.getLogger(UsuarioGestionService.class.getName());

    /**
     * Resumen plano de un usuario para la tabla de administración.
     */
    public record UsuarioResumen(int idUsuario, String username, String nombreCompleto, String rol,
            boolean cambioRequerido, boolean activo, boolean pinConfigurado, boolean totpHabilitado) {
    }

    private final EncriptadorPassword encriptador;
    private final UsuarioDAO usuarioDAO;
    private final AuditoriaDAO auditoriaDAO;
    private final ConnectionSupplier connectionSupplier;

    public UsuarioGestionService() {
        this(new UsuarioDAOImpl(), new AuditoriaDAOImpl(), new EncriptadorPassword(), ConexionBD::getConnection);
    }

    public UsuarioGestionService(UsuarioDAO usuarioDAO,
                                 AuditoriaDAO auditoriaDAO,
                                 EncriptadorPassword encriptador,
                                 ConnectionSupplier connectionSupplier) {
        this.usuarioDAO = Objects.requireNonNull(usuarioDAO, "UsuarioDAO requerido");
        this.auditoriaDAO = Objects.requireNonNull(auditoriaDAO, "AuditoriaDAO requerido");
        this.encriptador = Objects.requireNonNull(encriptador, "EncriptadorPassword requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    /**
     * Evalúa en modo fail-closed si el operador autenticado posee {@link Permiso#USUARIO_GESTIONAR}.
     */
    public boolean tienePermisoGestionUsuarios() {
        SesionUsuario sesion = SesionManager.getSesionActiva();
        Usuario actual = AuthService.getUsuarioSesionActual();
        if (actual != null) {
            if (sesion != null && sesion.getIdUsuario() == actual.getIdUsuario()
                    && actual.getNombreRol() != null
                    && actual.getNombreRol().equalsIgnoreCase(sesion.getCodigoRol())) {
                return sesion.tienePermiso(Permiso.USUARIO_GESTIONAR);
            }
            if (actual.getNombreRol() == null || actual.getNombreRol().isBlank()) {
                return false;
            }
            return AutorizacionService.permisosPorDefectoParaRol(actual.getNombreRol())
                    .contains(Permiso.USUARIO_GESTIONAR);
        }
        return sesion != null && sesion.tienePermiso(Permiso.USUARIO_GESTIONAR);
    }

    public void exigirPermisoGestionUsuarios() throws NegocioException {
        if (!tienePermisoGestionUsuarios()) {
            throw new NegocioException(
                    CodigoError.ACCESO_DENEGADO,
                    "Acceso denegado: Se requiere el permiso USUARIO_GESTIONAR para administrar usuarios.");
        }
    }

    private static void validarPasswordTemporal(String passwordTemporal) throws NegocioException {
        if (passwordTemporal == null || passwordTemporal.isBlank()
                || !EncriptadorPassword.cumplePoliticaComplejidad(passwordTemporal)) {
            throw new NegocioException(
                    CodigoError.VALIDACION_ENTRADA,
                    "Debe ingresar una contraseña temporal válida (mínimo 8 caracteres, mayúscula, minúscula y dígito).");
        }
    }

    /**
     * Lista todos los usuarios con su estado de cambio de clave, PIN y 2FA.
     */
    public List<UsuarioResumen> listarUsuarios() {
        List<UsuarioResumen> filas = new ArrayList<>();
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new IllegalStateException("Sin conexión activa al listar usuarios.");
            }
            for (UsuarioResumenDTO dto : usuarioDAO.listarResumenesUsuarios(conn)) {
                filas.add(new UsuarioResumen(
                        dto.idUsuario(),
                        dto.username(),
                        dto.nombreCompleto(),
                        dto.rol(),
                        dto.cambioRequerido(),
                        dto.activo(),
                        dto.pinConfigurado(),
                        dto.totpHabilitado()
                ));
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Error cargando usuarios desde BD", e);
            throw new IllegalStateException("No se pudo listar los usuarios registrados: " + e.getMessage(), e);
        }
        return filas;
    }

    /**
     * Resetea la contraseña de un usuario forzando {@code cambio_password_requerido = 1} (§2.4).
     */
    public void resetearPasswordForzandoCambio(int idUsuario, String passwordTemporal)
            throws NegocioException, SQLException {
        exigirPermisoGestionUsuarios();
        validarPasswordTemporal(passwordTemporal);
        String hash = encriptador.hashear(passwordTemporal);
        try (Connection conn = connectionSupplier.getConnection()) {
            usuarioDAO.resetearPasswordForzandoCambio(conn, idUsuario, hash);
        }
    }

    /**
     * Crea o actualiza un usuario con contraseña temporal y {@code cambio_password_requerido = 1}.
     * El PIN nunca se persiste en texto plano: la columna {@code pin} queda en NULL.
     */
    public void crearOActualizarUsuario(int idRol, String user, String nombreCompleto, String rol,
            String passwordTemporal, boolean activo, String dni, BigDecimal sueldo, String horario)
            throws NegocioException, SQLException {
        exigirPermisoGestionUsuarios();
        validarPasswordTemporal(passwordTemporal);
        String hash = encriptador.hashear(passwordTemporal);
        BigDecimal sueldoNorm = (sueldo != null ? sueldo : new BigDecimal("1200.00"))
                .setScale(2, RoundingMode.HALF_UP);
        try (Connection conn = connectionSupplier.getConnection()) {
            usuarioDAO.crearOActualizarUsuario(
                    conn, idRol, user, nombreCompleto, rol, hash, activo, dni, sueldoNorm, horario);
        }
    }

    /**
     * Actualiza el PIN de tablet almacenando únicamente su hash BCrypt y limpiando la columna
     * {@code pin} en texto plano.
     */
    public void actualizarPinUsuario(int idUsuario, String pin) throws NegocioException, SQLException {
        exigirPermisoGestionUsuarios();
        if (pin == null || !pin.trim().matches("^\\d{4,6}$")) {
            throw new NegocioException(
                    CodigoError.VALIDACION_ENTRADA,
                    "El PIN debe contener entre 4 y 6 dígitos numéricos.");
        }
        String hash = EncriptadorPassword.generarHash(pin.trim());
        try (Connection conn = connectionSupplier.getConnection()) {
            usuarioDAO.actualizarPinHashSeguro(conn, idUsuario, hash);
        }
    }

    /**
     * Habilita o deshabilita 2FA TOTP de un usuario y registra el evento en la bitácora inmutable.
     */
    public void actualizarConfiguracion2FA(int idUsuario, String username, String secretoBase32,
            boolean habilitar, int actorId) throws SQLException {
        int actorValido = ActorContext.requireUserId(actorId, "usuarioGestion.actualizarConfiguracion2FA");
        try (Connection conn = connectionSupplier.getConnection()) {
            usuarioDAO.actualizarConfiguracion2FA(conn, idUsuario, secretoBase32, habilitar);
            auditoriaDAO.registrarEventoSeguro(
                    conn, actorValido, habilitar ? "ACTIVAR_2FA" : "DESACTIVAR_2FA", "USUARIO", null,
                    "2FA TOTP " + (habilitar ? "activado" : "desactivado") + " para usuario " + username);
        }
    }
}
