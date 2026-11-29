package com.foodcore.dao;

import com.foodcore.model.Asistencia;
import com.foodcore.model.Empleado;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.UsuarioResumenDTO;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface UsuarioDAO {
    int MAX_INTENTOS_FALLIDOS = 5;

    Optional<Usuario> autenticar(Connection conn, String username, String password) throws SQLException;
    Optional<Usuario> buscarPorUsername(Connection conn, String username) throws SQLException;
    void registrarIntentoFallido(Connection conn, int idUsuario, int nuevosIntentos, boolean bloquear15Minutos) throws SQLException;
    void resetearIntentosLogin(Connection conn, int idUsuario) throws SQLException;
    void actualizarPasswordObligatorio(Connection conn, int idUsuario, String nuevoPasswordHash) throws SQLException;
    void actualizarPasswordHash(Connection conn, int idUsuario, String nuevoPasswordHash) throws SQLException;
    Optional<Empleado> buscarEmpleadoPorDni(Connection conn, String dni) throws SQLException;
    Optional<Asistencia> obtenerAsistenciaHoy(Connection conn, int idEmpleado) throws SQLException;
    void registrarIngresoAsistencia(Connection conn, Asistencia asistencia) throws SQLException;
    void registrarSalidaAsistencia(Connection conn, int idAsistencia, LocalTime horaSalida) throws SQLException;

    Optional<Usuario> buscarPorDniOPin(Connection conn, String credencial) throws SQLException;
    List<Usuario> listarTodosActivos(Connection conn) throws SQLException;
    boolean actualizarDatosLaborales(Connection conn, int idUsuario, String dni, String pin,
                                     BigDecimal sueldoBase, String horarioLaboral,
                                     LocalTime horaEntrada, LocalTime horaSalida) throws SQLException;
    boolean actualizarPin(Connection conn, int idUsuario, String pinPlano, String pinHash) throws SQLException;
    Optional<Usuario> autenticarPorPin(Connection conn, int idUsuario, String pinPlano) throws SQLException;
    Optional<Usuario> autenticarPorPinGeneral(Connection conn, String pinPlano) throws SQLException;
    Optional<Usuario> buscarPorId(Connection conn, int idUsuario) throws SQLException;
    boolean actualizarConfiguracion2FA(Connection conn, int idUsuario, String totpSecret, boolean habilitado) throws SQLException;
    boolean registrarInvalidacionTokensAntes(Connection conn, int idUsuario, long epochMillis) throws SQLException;
    Optional<Long> obtenerTokensInvalidadosAntes(Connection conn, int idUsuario) throws SQLException;

    List<UsuarioResumenDTO> listarResumenesUsuarios(Connection conn) throws SQLException;
    void resetearPasswordForzandoCambio(Connection conn, int idUsuario, String passwordHash) throws SQLException;
    void crearOActualizarUsuario(Connection conn, int idRol, String username, String nombreCompleto,
                                 String rol, String passwordHash, boolean activo,
                                 String dni, BigDecimal sueldoBase, String horarioLaboral) throws SQLException;
    void actualizarPinHashSeguro(Connection conn, int idUsuario, String pinHash) throws SQLException;
}
