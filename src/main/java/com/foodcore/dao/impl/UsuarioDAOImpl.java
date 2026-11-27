package com.foodcore.dao.impl;

import com.foodcore.api.security.JwtService;
import com.foodcore.dao.UsuarioDAO;
import com.foodcore.model.Asistencia;
import com.foodcore.model.Empleado;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.UsuarioResumenDTO;
import com.foodcore.security.EncriptadorPassword;
import com.foodcore.security.TotpService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Implementación canónica JDBC de {@link UsuarioDAO} en {@code com.foodcore.dao.impl}.
 */
public class UsuarioDAOImpl implements UsuarioDAO {

    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private final EncriptadorPassword encriptador = new EncriptadorPassword();
    private final TotpService totpService = new TotpService();

    @Override
    public Optional<Usuario> autenticar(Connection conn, String username, String password) throws SQLException {
        Optional<Usuario> userOpt = buscarPorUsername(conn, username);
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }
        Usuario u = userOpt.get();
        if (!u.isActivo() || estaBloqueado(u)) {
            return Optional.empty();
        }
        String hash = u.getPasswordHash();
        boolean coincide = hash != null && hash.startsWith("$2") && encriptador.verificar(password, hash);
        return coincide ? Optional.of(u) : Optional.empty();
    }

    @Override
    public Optional<Usuario> buscarPorUsername(Connection conn, String username) throws SQLException {
        String sql = "SELECT u.*, r.nombre AS rol_nombre, CONCAT(e.nombres, ' ', e.apellidos) AS empleado_nombre "
            + "FROM usuario u "
            + "JOIN rol r ON u.id_rol = r.id_rol "
            + "JOIN empleado e ON u.id_empleado = e.id_empleado "
            + "WHERE u.username = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Usuario u = new Usuario();
                    u.setIdUsuario(rs.getInt("id_usuario"));
                    u.setIdEmpleado(rs.getInt("id_empleado"));
                    u.setIdRol(rs.getInt("id_rol"));
                    u.setUsername(rs.getString("username"));
                    u.setPasswordHash(rs.getString("password_hash"));
                    u.setActivo(rs.getBoolean("activo"));
                    u.setNombreRol(rs.getString("rol_nombre"));
                    u.setNombreEmpleado(rs.getString("empleado_nombre"));
                    mapearCamposBloqueoYLogin(rs, u);
                    mapearCamposPinYSeguridad(rs, u);
                    return Optional.of(u);
                }
            }
        }
        return Optional.empty();
    }

    private static LocalDateTime leerFechaLima(ResultSet rs, String columna) throws SQLException {
        Timestamp ts = rs.getTimestamp(columna);
        return ts != null ? ts.toInstant().atZone(ZONA_LIMA).toLocalDateTime() : null;
    }

    @Override
    public void registrarIntentoFallido(Connection conn, int idUsuario, int nuevosIntentos, boolean bloquear15Minutos)
            throws SQLException {
        // MySQL evalúa asignaciones SET de izquierda a derecha: intentos_fallidos ya contiene el valor incrementado.
        String sql = "UPDATE usuario "
                + "SET intentos_fallidos = intentos_fallidos + 1, "
                + "    bloqueado_hasta = CASE WHEN (? = 1 OR intentos_fallidos >= ?) THEN ? ELSE bloqueado_hasta END "
                + "WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bloquear15Minutos ? 1 : 0);
            ps.setInt(2, UsuarioDAO.MAX_INTENTOS_FALLIDOS);
            ps.setObject(3, LocalDateTime.now(ZONA_LIMA).plusMinutes(15));
            ps.setInt(4, idUsuario);
            ps.executeUpdate();
        }
    }

    @Override
    public void resetearIntentosLogin(Connection conn, int idUsuario) throws SQLException {
        String sql = "UPDATE usuario SET intentos_fallidos = 0, bloqueado_hasta = NULL, ultimo_login = ? WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, LocalDateTime.now(ZONA_LIMA));
            ps.setInt(2, idUsuario);
            ps.executeUpdate();
        }
    }

    @Override
    public void actualizarPasswordObligatorio(Connection conn, int idUsuario, String nuevoPasswordHash) throws SQLException {
        String sql = "UPDATE usuario SET password_hash = ?, cambio_password_requerido = FALSE WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, nuevoPasswordHash);
            ps.setInt(2, idUsuario);
            ps.executeUpdate();
        }
    }

    @Override
    public void actualizarPasswordHash(Connection conn, int idUsuario, String nuevoPasswordHash) throws SQLException {
        String sql = "UPDATE usuario SET password_hash = ? WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, nuevoPasswordHash);
            ps.setInt(2, idUsuario);
            ps.executeUpdate();
        }
    }

    @Override
    public Optional<Empleado> buscarEmpleadoPorDni(Connection conn, String dni) throws SQLException {
        String sql = "SELECT * FROM empleado WHERE dni = ? AND estado = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, dni);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Empleado e = new Empleado(
                        rs.getInt("id_empleado"),
                        rs.getString("dni"),
                        rs.getString("nombres"),
                        rs.getString("apellidos"),
                        rs.getString("telefono"),
                        rs.getString("cargo"),
                        rs.getBigDecimal("sueldo_base"),
                        rs.getDate("fecha_ingreso").toLocalDate(),
                        rs.getBoolean("estado")
                    );
                    return Optional.of(e);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Asistencia> obtenerAsistenciaHoy(Connection conn, int idEmpleado) throws SQLException {
        String sql = "SELECT * FROM asistencia WHERE id_empleado = ? AND fecha = CURRENT_DATE() ORDER BY id_asistencia DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idEmpleado);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Asistencia a = new Asistencia();
                    a.setIdAsistencia(rs.getInt("id_asistencia"));
                    a.setIdEmpleado(rs.getInt("id_empleado"));
                    a.setFecha(rs.getDate("fecha").toLocalDate());
                    a.setHoraIngreso(rs.getTime("hora_ingreso").toLocalTime());
                    Time salida = rs.getTime("hora_salida");
                    if (salida != null) {
                        a.setHoraSalida(salida.toLocalTime());
                    }
                    a.setEstado(rs.getString("estado"));
                    return Optional.of(a);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public void registrarIngresoAsistencia(Connection conn, Asistencia asistencia) throws SQLException {
        String sql = "INSERT INTO asistencia (id_empleado, fecha, hora_ingreso, estado) VALUES (?, CURRENT_DATE(), CURRENT_TIME(), ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, asistencia.getIdEmpleado());
            ps.setString(2, asistencia.getEstado() != null ? asistencia.getEstado() : "ASISTIO");
            ps.executeUpdate();
        }
    }

    @Override
    public void registrarSalidaAsistencia(Connection conn, int idAsistencia, LocalTime horaSalida) throws SQLException {
        String sql = "UPDATE asistencia SET hora_salida = ? WHERE id_asistencia = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTime(1, Time.valueOf(horaSalida));
            ps.setInt(2, idAsistencia);
            ps.executeUpdate();
        }
    }

    @Override
    public Optional<Usuario> buscarPorDniOPin(Connection conn, String credencial) throws SQLException {
        if (credencial == null || credencial.trim().isEmpty()) {
            return Optional.empty();
        }
        String q = credencial.trim();
        String sql = "SELECT u.*, r.nombre AS rol_nombre, CONCAT(COALESCE(e.nombres, u.username), ' ', COALESCE(e.apellidos, '')) AS empleado_nombre "
                + "FROM usuario u "
                + "LEFT JOIN rol r ON u.id_rol = r.id_rol "
                + "LEFT JOIN empleado e ON u.id_empleado = e.id_empleado "
                + "WHERE u.activo = 1 AND (u.dni = ? OR e.dni = ?) "
                + "LIMIT 1";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, q);
            ps.setString(2, q);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearUsuarioCompleto(rs));
                }
            }
        }
        if (q.matches("^\\d{4,6}$")) {
            return autenticarPorPinGeneral(conn, q);
        }
        return Optional.empty();
    }

    @Override
    public List<Usuario> listarTodosActivos(Connection conn) throws SQLException {
        String sql = "SELECT u.*, r.nombre AS rol_nombre, CONCAT(COALESCE(e.nombres, u.username), ' ', COALESCE(e.apellidos, '')) AS empleado_nombre "
                + "FROM usuario u "
                + "LEFT JOIN rol r ON u.id_rol = r.id_rol "
                + "LEFT JOIN empleado e ON u.id_empleado = e.id_empleado "
                + "WHERE u.activo = 1 "
                + "ORDER BY u.id_usuario ASC";

        List<Usuario> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(mapearUsuarioCompleto(rs));
            }
        }
        return lista;
    }

    @Override
    public boolean actualizarDatosLaborales(Connection conn, int idUsuario, String dni, String pin,
                                            BigDecimal sueldoBase, String horarioLaboral,
                                            LocalTime horaEntrada, LocalTime horaSalida) throws SQLException {
        BigDecimal sueldoNorm = sueldoBase != null
                ? sueldoBase.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        boolean actualizarHashPin = pin != null && !pin.isBlank();
        if (actualizarHashPin) {
            String pinHash = pin.trim().startsWith("$2") ? pin.trim() : encriptador.hashear(pin.trim());
            String sql = "UPDATE usuario SET dni = ?, pin = NULL, pin_hash = ?, sueldo_base = ?, horario_laboral = ?, "
                    + "hora_entrada_programada = ?, hora_salida_programada = ? WHERE id_usuario = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, dni);
                ps.setString(2, pinHash);
                ps.setBigDecimal(3, sueldoNorm);
                ps.setString(4, horarioLaboral);
                ps.setTime(5, horaEntrada != null ? Time.valueOf(horaEntrada) : Time.valueOf("08:00:00"));
                ps.setTime(6, horaSalida != null ? Time.valueOf(horaSalida) : Time.valueOf("16:00:00"));
                ps.setInt(7, idUsuario);
                return ps.executeUpdate() > 0;
            }
        }
        String sql = "UPDATE usuario SET dni = ?, pin = NULL, sueldo_base = ?, horario_laboral = ?, "
                + "hora_entrada_programada = ?, hora_salida_programada = ? WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, dni);
            ps.setBigDecimal(2, sueldoNorm);
            ps.setString(3, horarioLaboral);
            ps.setTime(4, horaEntrada != null ? Time.valueOf(horaEntrada) : Time.valueOf("08:00:00"));
            ps.setTime(5, horaSalida != null ? Time.valueOf(horaSalida) : Time.valueOf("16:00:00"));
            ps.setInt(6, idUsuario);
            return ps.executeUpdate() > 0;
        }
    }

    @Override
    public boolean actualizarPin(Connection conn, int idUsuario, String pinPlano, String pinHash) throws SQLException {
        String hashSeguro = (pinHash != null && pinHash.startsWith("$2"))
                ? pinHash
                : (pinPlano != null && !pinPlano.isBlank() ? encriptador.hashear(pinPlano.trim()) : null);
        String sql = "UPDATE usuario SET pin = NULL, pin_hash = ? WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, hashSeguro);
            ps.setInt(2, idUsuario);
            return ps.executeUpdate() > 0;
        }
    }

    @Override
    public Optional<Usuario> autenticarPorPin(Connection conn, int idUsuario, String pinPlano) throws SQLException {
        String sql = "SELECT u.*, r.nombre AS rol_nombre, CONCAT(COALESCE(e.nombres, u.username), ' ', COALESCE(e.apellidos, '')) AS empleado_nombre "
                + "FROM usuario u "
                + "LEFT JOIN rol r ON u.id_rol = r.id_rol "
                + "LEFT JOIN empleado e ON u.id_empleado = e.id_empleado "
                + "WHERE u.id_usuario = ? AND u.activo = 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idUsuario);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Usuario u = mapearUsuarioCompleto(rs);
                    if (esElegibleParaPin(u) && verificarPin(pinPlano, u)) {
                        return Optional.of(u);
                    }
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Usuario> autenticarPorPinGeneral(Connection conn, String pinPlano) throws SQLException {
        List<Usuario> activos = listarTodosActivos(conn);
        for (Usuario u : activos) {
            if (esElegibleParaPin(u) && verificarPin(pinPlano, u)) {
                return Optional.of(u);
            }
        }
        return Optional.empty();
    }

    private boolean esElegibleParaPin(Usuario u) {
        if (u == null || !u.isActivo() || estaBloqueado(u) || u.isTotpHabilitado()) {
            return false;
        }
        String rolNorm = JwtService.normalizarRol(u.getNombreRol());
        return !"ADMIN".equals(rolNorm) && !"SUPERVISOR".equals(rolNorm);
    }

    private static boolean estaBloqueado(Usuario u) {
        return u != null
                && u.getBloqueadoHasta() != null
                && u.getBloqueadoHasta().isAfter(LocalDateTime.now(ZONA_LIMA));
    }

    private boolean verificarPin(String pinPlano, Usuario u) {
        if (pinPlano == null || pinPlano.isBlank() || u == null) {
            return false;
        }
        String hash = u.getPinHash();
        return hash != null && hash.startsWith("$2") && encriptador.verificar(pinPlano, hash);
    }

    private Usuario mapearUsuarioCompleto(ResultSet rs) throws SQLException {
        Usuario u = new Usuario();
        u.setIdUsuario(rs.getInt("id_usuario"));
        u.setIdEmpleado(rs.getInt("id_empleado"));
        u.setIdRol(rs.getInt("id_rol"));
        u.setUsername(rs.getString("username"));
        u.setPasswordHash(rs.getString("password_hash"));
        u.setActivo(rs.getBoolean("activo"));
        u.setNombreRol(rs.getString("rol_nombre"));
        u.setNombreEmpleado(rs.getString("empleado_nombre"));

        mapearCamposBloqueoYLogin(rs, u);
        mapearCamposPinYSeguridad(rs, u);
        if (ResultSetColumnHelper.hasColumn(rs, "sueldo_base")) {
            BigDecimal sueldo = rs.getBigDecimal("sueldo_base");
            u.setSueldoBase(sueldo != null
                    ? sueldo.setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        }
        if (ResultSetColumnHelper.hasColumn(rs, "horario_laboral")) {
            u.setHorarioLaboral(rs.getString("horario_laboral"));
        }
        Time te = ResultSetColumnHelper.getTimeIfPresent(rs, "hora_entrada_programada");
        if (te != null) {
            u.setHoraEntradaProgramada(te.toLocalTime());
        }
        Time ts = ResultSetColumnHelper.getTimeIfPresent(rs, "hora_salida_programada");
        if (ts != null) {
            u.setHoraSalidaProgramada(ts.toLocalTime());
        }
        return u;
    }

    private void mapearCamposBloqueoYLogin(ResultSet rs, Usuario u) throws SQLException {
        Integer intentos = ResultSetColumnHelper.getIntIfPresent(rs, "intentos_fallidos");
        u.setIntentosFallidos(intentos != null ? intentos : 0);
        if (ResultSetColumnHelper.hasColumn(rs, "bloqueado_hasta")) {
            u.setBloqueadoHasta(leerFechaLima(rs, "bloqueado_hasta"));
        }
        u.setCambioPasswordRequerido(
                ResultSetColumnHelper.getBooleanIfPresent(rs, "cambio_password_requerido", false));
        if (ResultSetColumnHelper.hasColumn(rs, "ultimo_login")) {
            u.setUltimoLogin(leerFechaLima(rs, "ultimo_login"));
        }
    }

    @Override
    public Optional<Usuario> buscarPorId(Connection conn, int idUsuario) throws SQLException {
        String sql = "SELECT u.*, r.nombre AS rol_nombre, "
                + "CONCAT(COALESCE(e.nombres, u.username), ' ', COALESCE(e.apellidos, '')) AS empleado_nombre "
                + "FROM usuario u "
                + "JOIN rol r ON u.id_rol = r.id_rol "
                + "LEFT JOIN empleado e ON u.id_empleado = e.id_empleado "
                + "WHERE u.id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idUsuario);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearUsuarioCompleto(rs));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean actualizarConfiguracion2FA(Connection conn, int idUsuario, String totpSecret,
            boolean habilitado) throws SQLException {
        String secretoPersistido = totpSecret != null
                ? totpService.protegerSecretoParaAlmacenamiento(totpSecret)
                : null;
        String sql = "UPDATE usuario SET totp_secret = ?, totp_habilitado = ? WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, secretoPersistido);
            ps.setBoolean(2, habilitado);
            ps.setInt(3, idUsuario);
            return ps.executeUpdate() > 0;
        }
    }

    @Override
    public boolean registrarInvalidacionTokensAntes(Connection conn, int idUsuario, long epochMillis)
            throws SQLException {
        String sql = "UPDATE usuario SET tokens_invalidados_antes = GREATEST(tokens_invalidados_antes, ?) "
                + "WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, epochMillis);
            ps.setInt(2, idUsuario);
            return ps.executeUpdate() > 0;
        }
    }

    @Override
    public Optional<Long> obtenerTokensInvalidadosAntes(Connection conn, int idUsuario) throws SQLException {
        String sql = "SELECT tokens_invalidados_antes FROM usuario WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idUsuario);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(rs.getLong("tokens_invalidados_antes"));
                }
            }
        }
        return Optional.empty();
    }

    private void mapearCamposPinYSeguridad(ResultSet rs, Usuario u) throws SQLException {
        if (ResultSetColumnHelper.hasColumn(rs, "dni")) {
            u.setDni(rs.getString("dni"));
        }
        u.setPin(null);
        if (ResultSetColumnHelper.hasColumn(rs, "pin_hash")) {
            u.setPinHash(rs.getString("pin_hash"));
        }
        if (ResultSetColumnHelper.hasColumn(rs, "totp_secret")) {
            u.setTotpSecret(rs.getString("totp_secret"));
        }
        u.setTotpHabilitado(ResultSetColumnHelper.getBooleanIfPresent(rs, "totp_habilitado", false));
        Long invAntes = ResultSetColumnHelper.getLongIfPresent(rs, "tokens_invalidados_antes");
        if (invAntes != null) {
            u.setTokensInvalidadosAntes(invAntes);
        }
    }

    @Override
    public List<UsuarioResumenDTO> listarResumenesUsuarios(Connection conn) throws SQLException {
        String sql = "SELECT id_usuario, username, COALESCE(nombre_completo, username) AS nom, codigo_rol, "
                + "cambio_password_requerido, activo, pin_hash, COALESCE(totp_habilitado, 0) AS totp_habilitado "
                + "FROM usuario ORDER BY id_usuario ASC";
        List<UsuarioResumenDTO> filas = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String pinHash = rs.getString("pin_hash");
                filas.add(new UsuarioResumenDTO(
                        rs.getInt("id_usuario"),
                        rs.getString("username"),
                        rs.getString("nom"),
                        rs.getString("codigo_rol"),
                        rs.getBoolean("cambio_password_requerido"),
                        rs.getBoolean("activo"),
                        pinHash != null && !pinHash.isBlank(),
                        rs.getBoolean("totp_habilitado")
                ));
            }
        }
        return filas;
    }

    @Override
    public void resetearPasswordForzandoCambio(Connection conn, int idUsuario, String passwordHash)
            throws SQLException {
        String sql = "UPDATE usuario SET password_hash = ?, hash_password = ?, cambio_password_requerido = 1, "
                + "intentos_fallidos = 0, bloqueado_hasta = NULL WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, passwordHash);
            ps.setString(2, passwordHash);
            ps.setInt(3, idUsuario);
            ps.executeUpdate();
        }
    }

    @Override
    public void crearOActualizarUsuario(Connection conn, int idRol, String username, String nombreCompleto,
            String rol, String passwordHash, boolean activo, String dni, BigDecimal sueldoBase,
            String horarioLaboral) throws SQLException {
        BigDecimal sueldoNorm = (sueldoBase != null ? sueldoBase : new BigDecimal("1200.00"))
                .setScale(2, RoundingMode.HALF_UP);
        String sql = "INSERT INTO usuario (id_empleado, id_rol, username, nombre_usuario, nombre_completo, "
                + "password_hash, hash_password, codigo_rol, activo, cambio_password_requerido, dni, pin, pin_hash, sueldo_base, horario_laboral) "
                + "VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, NULL, NULL, ?, ?) "
                + "ON DUPLICATE KEY UPDATE nombre_completo = VALUES(nombre_completo), codigo_rol = VALUES(codigo_rol), activo = VALUES(activo), "
                + "dni = VALUES(dni), sueldo_base = VALUES(sueldo_base), horario_laboral = VALUES(horario_laboral)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idRol);
            ps.setString(2, username);
            ps.setString(3, username);
            ps.setString(4, nombreCompleto);
            ps.setString(5, passwordHash);
            ps.setString(6, passwordHash);
            ps.setString(7, rol);
            ps.setBoolean(8, activo);
            ps.setString(9, dni);
            ps.setBigDecimal(10, sueldoNorm);
            ps.setString(11, horarioLaboral);
            ps.executeUpdate();
        }
    }

    @Override
    public void actualizarPinHashSeguro(Connection conn, int idUsuario, String pinHash) throws SQLException {
        String sql = "UPDATE usuario SET pin = NULL, pin_hash = ? WHERE id_usuario = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pinHash);
            ps.setInt(2, idUsuario);
            ps.executeUpdate();
        }
    }
}
