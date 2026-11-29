package com.foodcore.service;

import com.foodcore.dao.MesaDAO;
import com.foodcore.dao.ReservaDAO;
import com.foodcore.dao.impl.MesaDAOImpl;
import com.foodcore.dao.impl.ReservaDAOImpl;
import com.foodcore.model.ReservaMesa;
import com.foodcore.util.ConexionBD;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class ReservasService {

    public static final int TOLERANCIA_SENTADO_MINUTOS = 60;
    public static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");

    public enum EstadoVentanaSentado {
        PERMITIDO,
        OTRA_FECHA,
        FUERA_DE_VENTANA_ANTICIPADA
    }

    public record ValidacionSentado(
            EstadoVentanaSentado estado,
            long minutosAnticipacion,
            String mensaje) {
    }

    private final ReservaDAO reservaDAO;
    private final MesaDAO mesaDAO;

    public ReservasService() {
        this(new ReservaDAOImpl(), new MesaDAOImpl());
    }

    public ReservasService(ReservaDAO reservaDAO) {
        this(reservaDAO, new MesaDAOImpl());
    }

    public ReservasService(ReservaDAO reservaDAO, MesaDAO mesaDAO) {
        this.reservaDAO = reservaDAO;
        this.mesaDAO = mesaDAO != null ? mesaDAO : new MesaDAOImpl();
    }

    public static void validarFechaHoraCreacion(LocalDate fecha, LocalTime hora, LocalDateTime ahora) {
        if (fecha == null || hora == null) {
            throw new IllegalArgumentException("La fecha y hora de la reserva son obligatorias.");
        }
        LocalDateTime ref = ahora != null ? ahora : LocalDateTime.now(ZONA_LIMA);
        LocalDateTime reservaDt = LocalDateTime.of(fecha, hora);
        if (reservaDt.isBefore(ref.minusMinutes(1))) {
            throw new IllegalArgumentException(
                    "No se pueden crear reservas en fecha u hora pasada (" + fecha + " " + hora + ").");
        }
    }

    public static ValidacionSentado validarVentanaSentado(ReservaMesa reserva, LocalDateTime ahora) {
        if (reserva == null || reserva.getFecha() == null || reserva.getHora() == null) {
            return new ValidacionSentado(
                    EstadoVentanaSentado.OTRA_FECHA,
                    0L,
                    "La reserva no tiene fecha ni hora programada.");
        }
        LocalDateTime ref = ahora != null ? ahora : LocalDateTime.now(ZONA_LIMA);
        LocalDate fechaRes = reserva.getFecha();
        LocalTime horaRes = reserva.getHora();

        if (!fechaRes.equals(ref.toLocalDate())) {
            return new ValidacionSentado(
                    EstadoVentanaSentado.OTRA_FECHA,
                    0L,
                    "Solo se puede sentar comensales de reservas programadas para hoy ("
                            + ref.toLocalDate() + "). Reserva registrada para " + fechaRes + ".");
        }

        LocalDateTime reservaDt = LocalDateTime.of(fechaRes, horaRes);
        long minutosFaltantes = Duration.between(ref, reservaDt).toMinutes();
        if (minutosFaltantes > TOLERANCIA_SENTADO_MINUTOS) {
            return new ValidacionSentado(
                    EstadoVentanaSentado.FUERA_DE_VENTANA_ANTICIPADA,
                    minutosFaltantes,
                    "La reserva está programada para las " + reserva.getHoraTexto()
                            + " (faltan " + minutosFaltantes + " min, tolerancia máxima "
                            + TOLERANCIA_SENTADO_MINUTOS + " min). ¿Desea ocupar la mesa de todas formas?");
        }

        return new ValidacionSentado(EstadoVentanaSentado.PERMITIDO, Math.max(0L, minutosFaltantes), "");
    }

    public static boolean excedeCapacidadMesa(int pax, int capacidadMesa) {
        return capacidadMesa > 0 && pax > capacidadMesa;
    }

    public int registrarReserva(ReservaMesa r) throws SQLException {
        return registrarReserva(r, LocalDateTime.now(ZONA_LIMA));
    }

    public int registrarReserva(ReservaMesa r, LocalDateTime ahoraReferencia) throws SQLException {
        if (r.getClienteNombre() == null || r.getClienteNombre().trim().isEmpty()) {
            throw new IllegalArgumentException("El nombre del cliente es obligatorio");
        }
        if (r.getClienteTelefono() == null || r.getClienteTelefono().trim().isEmpty()) {
            throw new IllegalArgumentException("El teléfono o WhatsApp es obligatorio para confirmación");
        }
        LocalDateTime ref = ahoraReferencia != null ? ahoraReferencia : LocalDateTime.now(ZONA_LIMA);
        if (r.getFecha() == null) {
            r.setFecha(ref.toLocalDate());
        }
        if (r.getHora() == null) {
            r.setHora(ref.toLocalTime());
        }
        validarFechaHoraCreacion(r.getFecha(), r.getHora(), ref);

        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.crearReserva(conn, r);
        }
    }

    public boolean sentarReserva(ReservaMesa reserva, boolean confirmarAnticipada, LocalDateTime ahoraReferencia)
            throws SQLException {
        if (reserva == null || reserva.getIdReserva() <= 0) {
            throw new IllegalArgumentException("Reserva seleccionada inválida.");
        }
        ValidacionSentado validacion = validarVentanaSentado(reserva, ahoraReferencia);
        if (validacion.estado() == EstadoVentanaSentado.OTRA_FECHA) {
            throw new IllegalStateException(validacion.mensaje());
        }
        if (validacion.estado() == EstadoVentanaSentado.FUERA_DE_VENTANA_ANTICIPADA && !confirmarAnticipada) {
            throw new IllegalStateException(validacion.mensaje());
        }
        return actualizarEstado(reserva.getIdReserva(), "SENTADA");
    }

    public List<ReservaMesa> listarTodas() throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.listarTodas(conn);
        }
    }

    public List<ReservaMesa> listarPorFecha(LocalDate fecha) throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.listarPorFecha(conn, fecha);
        }
    }

    public List<ReservaMesa> listarHoy() throws SQLException {
        return listarPorFecha(LocalDate.now(ZONA_LIMA));
    }

    public Optional<ReservaMesa> buscarReservaProximaParaMesa(String numeroMesa, int minutosMargen) throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.buscarReservaProximaParaMesa(
                    conn, numeroMesa, LocalDate.now(ZONA_LIMA), LocalTime.now(ZONA_LIMA), minutosMargen);
        }
    }

    public Map<String, ReservaMesa> listarReservasProximasPorMesa(int minutosMargen) throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.listarReservasProximasPorMesa(
                    conn, LocalDate.now(ZONA_LIMA), LocalTime.now(ZONA_LIMA), minutosMargen);
        }
    }

    public Map<String, ReservaMesa> listarReservasVigentesHoyPorMesa() throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            if (conn == null) {
                return Map.of();
            }
            return reservaDAO.listarReservasVigentesHoyPorMesa(
                    conn, LocalDate.now(ZONA_LIMA), LocalTime.now(ZONA_LIMA));
        }
    }

    public Map<String, Integer> obtenerCapacidadesMesas() throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            if (conn == null) {
                return Map.of();
            }
            return mesaDAO.obtenerCapacidadesMesas(conn);
        }
    }

    public boolean actualizarEstado(int idReserva, String estado) throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.actualizarEstado(conn, idReserva, estado);
        }
    }

    public boolean eliminarReserva(int idReserva) throws SQLException {
        try (Connection conn = ConexionBD.getConnection()) {
            return reservaDAO.eliminarReserva(conn, idReserva);
        }
    }
}
