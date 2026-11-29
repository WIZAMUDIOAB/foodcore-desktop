package com.foodcore.dao.impl;

import com.foodcore.dao.ReservaDAO;
import com.foodcore.model.ReservaMesa;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class ReservaDAOImpl implements ReservaDAO {

    @Override
    public int crearReserva(Connection conn, ReservaMesa r) throws SQLException {
        String sql = "INSERT INTO reserva_mesa (id_mesa, cliente_nombre, cliente_telefono, fecha, hora, personas, estado, notas, id_usuario_registro) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, r.getIdMesa());
            ps.setString(2, r.getClienteNombre());
            ps.setString(3, r.getClienteTelefono());
            ps.setDate(4, Date.valueOf(r.getFecha()));
            ps.setTime(5, Time.valueOf(r.getHora()));
            ps.setInt(6, r.getPersonas() > 0 ? r.getPersonas() : 2);
            ps.setString(7, r.getEstado() != null ? r.getEstado() : "CONFIRMADA");
            ps.setString(8, r.getNotas());
            if (r.getIdUsuarioRegistro() != null && r.getIdUsuarioRegistro() > 0) {
                ps.setInt(9, r.getIdUsuarioRegistro());
            } else {
                ps.setNull(9, java.sql.Types.INTEGER);
            }
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    int id = rs.getInt(1);
                    r.setIdReserva(id);
                    return id;
                }
            }
        }
        return 0;
    }

    @Override
    public List<ReservaMesa> listarTodas(Connection conn) throws SQLException {
        String sql = "SELECT DISTINCT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                + "ORDER BY r.fecha DESC, r.hora ASC";
        List<ReservaMesa> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(mapearReserva(rs));
            }
        }
        return lista;
    }

    @Override
    public List<ReservaMesa> listarPorFecha(Connection conn, LocalDate fecha) throws SQLException {
        String sql = "SELECT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                + "WHERE r.fecha = ? "
                + "ORDER BY r.hora ASC";
        List<ReservaMesa> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(fecha));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(mapearReserva(rs));
                }
            }
        }
        return lista;
    }

    private static final String SQL_RESERVA_PROXIMA_NORMAL =
            "SELECT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                    + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                    + "WHERE m.numero = ? AND r.fecha = ? AND r.estado IN ('CONFIRMADA', 'PENDIENTE') "
                    + "AND (r.hora BETWEEN ? AND ?) "
                    + "ORDER BY r.hora ASC LIMIT 1";

    private static final String SQL_RESERVA_PROXIMA_CRUCE =
            "SELECT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                    + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                    + "WHERE m.numero = ? AND r.fecha = ? AND r.estado IN ('CONFIRMADA', 'PENDIENTE') "
                    + "AND (r.hora >= ? OR r.hora <= ?) "
                    + "ORDER BY r.hora ASC LIMIT 1";

    @Override
    public Optional<ReservaMesa> buscarReservaProximaParaMesa(Connection conn, String numeroMesa, LocalDate fecha, LocalTime horaActual, int minutosMargen) throws SQLException {
        LocalTime inicio = horaActual.minusMinutes(15);
        LocalTime fin = horaActual.plusMinutes(minutosMargen);

        if (inicio.isAfter(fin)) {
            try (PreparedStatement ps = conn.prepareStatement(SQL_RESERVA_PROXIMA_CRUCE)) {
                ps.setString(1, numeroMesa);
                ps.setDate(2, Date.valueOf(fecha));
                ps.setTime(3, Time.valueOf(inicio));
                ps.setTime(4, Time.valueOf(fin));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapearReserva(rs));
                    }
                }
            }
        } else {
            try (PreparedStatement ps = conn.prepareStatement(SQL_RESERVA_PROXIMA_NORMAL)) {
                ps.setString(1, numeroMesa);
                ps.setDate(2, Date.valueOf(fecha));
                ps.setTime(3, Time.valueOf(inicio));
                ps.setTime(4, Time.valueOf(fin));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapearReserva(rs));
                    }
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Map<String, ReservaMesa> listarReservasProximasPorMesa(Connection conn, LocalDate fecha, LocalTime horaActual, int minutosMargen) throws SQLException {
        LocalTime inicio = horaActual.minusMinutes(15);
        LocalTime fin = horaActual.plusMinutes(minutosMargen);
        String sql = inicio.isAfter(fin)
                ? "SELECT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                        + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                        + "WHERE r.fecha = ? AND r.estado IN ('CONFIRMADA', 'PENDIENTE') "
                        + "AND (r.hora >= ? OR r.hora <= ?) "
                        + "ORDER BY r.hora ASC"
                : "SELECT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                        + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                        + "WHERE r.fecha = ? AND r.estado IN ('CONFIRMADA', 'PENDIENTE') "
                        + "AND (r.hora BETWEEN ? AND ?) "
                        + "ORDER BY r.hora ASC";

        Map<String, ReservaMesa> resultado = new HashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(fecha));
            ps.setTime(2, Time.valueOf(inicio));
            ps.setTime(3, Time.valueOf(fin));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ReservaMesa reserva = mapearReserva(rs);
                    String num = reserva.getNumeroMesa();
                    if (num != null && !num.isBlank()) {
                        resultado.putIfAbsent(num.trim(), reserva);
                    }
                }
            }
        }
        return resultado;
    }

    @Override
    public Map<String, ReservaMesa> listarReservasVigentesHoyPorMesa(Connection conn, LocalDate fecha, LocalTime horaActual) throws SQLException {
        LocalTime umbral = horaActual != null ? horaActual.minusMinutes(15) : LocalTime.MIN;
        String sql = "SELECT r.*, m.numero AS numero_mesa FROM reserva_mesa r "
                + "JOIN mesa m ON r.id_mesa = m.id_mesa "
                + "WHERE r.fecha = ? AND r.estado = 'CONFIRMADA' AND r.hora >= ? "
                + "ORDER BY r.hora ASC";
        Map<String, ReservaMesa> resultado = new HashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(fecha));
            ps.setTime(2, Time.valueOf(umbral));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ReservaMesa reserva = mapearReserva(rs);
                    String num = reserva.getNumeroMesa();
                    if (num != null && !num.isBlank()) {
                        resultado.putIfAbsent(num.trim(), reserva);
                    }
                }
            }
        }
        return resultado;
    }

    @Override
    public boolean actualizarEstado(Connection conn, int idReserva, String nuevoEstado) throws SQLException {
        String sql = "UPDATE reserva_mesa SET estado = ? WHERE id_reserva = ?";
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, nuevoEstado);
            ps.setInt(2, idReserva);
            updated = ps.executeUpdate();
        }
        if (updated > 0 && "SENTADA".equalsIgnoreCase(nuevoEstado)) {
            String sqlOcupar = "UPDATE mesa m JOIN reserva_mesa r ON m.id_mesa = r.id_mesa "
                    + "SET m.estado = 'OCUPADA', m.version = m.version + 1 "
                    + "WHERE r.id_reserva = ?";
            try (PreparedStatement psMesa = conn.prepareStatement(sqlOcupar)) {
                psMesa.setInt(1, idReserva);
                psMesa.executeUpdate();
            }
        } else if (updated > 0 && "CANCELADA".equalsIgnoreCase(nuevoEstado)) {
            String sqlLiberar = "UPDATE mesa m JOIN reserva_mesa r ON m.id_mesa = r.id_mesa "
                    + "SET m.estado = 'LIBRE', m.version = m.version + 1 "
                    + "WHERE r.id_reserva = ? AND m.estado = 'RESERVADA' AND m.id_pedido_actual IS NULL";
            try (PreparedStatement psLib = conn.prepareStatement(sqlLiberar)) {
                psLib.setInt(1, idReserva);
                psLib.executeUpdate();
            }
        }
        return updated > 0;
    }

    @Override
    public boolean eliminarReserva(Connection conn, int idReserva) throws SQLException {
        String sql = "DELETE FROM reserva_mesa WHERE id_reserva = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idReserva);
            return ps.executeUpdate() > 0;
        }
    }

    private ReservaMesa mapearReserva(ResultSet rs) throws SQLException {
        ReservaMesa r = new ReservaMesa();
        r.setIdReserva(rs.getInt("id_reserva"));
        r.setIdMesa(rs.getLong("id_mesa"));
        r.setNumeroMesa(rs.getString("numero_mesa"));
        r.setClienteNombre(rs.getString("cliente_nombre"));
        r.setClienteTelefono(rs.getString("cliente_telefono"));
        Date f = rs.getDate("fecha");
        if (f != null) {
            r.setFecha(f.toLocalDate());
        }
        Time h = rs.getTime("hora");
        if (h != null) {
            r.setHora(h.toLocalTime());
        }
        r.setPersonas(rs.getInt("personas"));
        r.setEstado(rs.getString("estado"));
        r.setNotas(rs.getString("notas"));
        int u = rs.getInt("id_usuario_registro");
        if (!rs.wasNull()) {
            r.setIdUsuarioRegistro(u);
        }
        return r;
    }
}
