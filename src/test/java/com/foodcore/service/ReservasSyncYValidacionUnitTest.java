package com.foodcore.service;

import com.foodcore.dao.MesaDAO;
import com.foodcore.dao.ReservaDAO;
import com.foodcore.dao.impl.ReservaDAOImpl;
import com.foodcore.model.ReservaMesa;
import com.foodcore.service.ReservasService.EstadoVentanaSentado;
import com.foodcore.service.ReservasService.ValidacionSentado;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservasSyncYValidacionUnitTest {

    @Test
    @DisplayName("Bloquea creación en fecha/hora pasada y valida ventana/fecha al sentar comensal")
    void validaFechasCreacionYSentado() {
        LocalDateTime ahora = LocalDateTime.of(2026, 6, 15, 18, 0);

        assertThrows(IllegalArgumentException.class,
                () -> ReservasService.validarFechaHoraCreacion(
                        LocalDate.of(2026, 6, 14), LocalTime.of(20, 0), ahora));
        assertThrows(IllegalArgumentException.class,
                () -> ReservasService.validarFechaHoraCreacion(
                        LocalDate.of(2026, 6, 15), LocalTime.of(17, 30), ahora));
        ReservasService.validarFechaHoraCreacion(LocalDate.of(2026, 6, 15), LocalTime.of(19, 0), ahora);

        ReservaMesa otroDia = new ReservaMesa(3L, "Ana", "999",
                LocalDate.of(2026, 6, 16), LocalTime.of(19, 0), 4, "");
        ValidacionSentado valOtroDia = ReservasService.validarVentanaSentado(otroDia, ahora);
        assertEquals(EstadoVentanaSentado.OTRA_FECHA, valOtroDia.estado());

        ReservaMesa muyTemprano = new ReservaMesa(3L, "Ana", "999",
                LocalDate.of(2026, 6, 15), LocalTime.of(21, 0), 4, "");
        ValidacionSentado valTemprano = ReservasService.validarVentanaSentado(muyTemprano, ahora);
        assertEquals(EstadoVentanaSentado.FUERA_DE_VENTANA_ANTICIPADA, valTemprano.estado());

        ReservaMesa enVentana = new ReservaMesa(3L, "Ana", "999",
                LocalDate.of(2026, 6, 15), LocalTime.of(18, 30), 4, "");
        ValidacionSentado valOk = ReservasService.validarVentanaSentado(enVentana, ahora);
        assertEquals(EstadoVentanaSentado.PERMITIDO, valOk.estado());

        assertFalse(ReservasService.excedeCapacidadMesa(4, 4));
        assertTrue(ReservasService.excedeCapacidadMesa(6, 4));
    }

    @Test
    @DisplayName("ReservaDAOImpl.actualizarEstado('SENTADA') actualiza mesa a OCUPADA en Salón")
    void alSentarReservaPasaMesaAOcupada() throws Exception {
        List<String> sqlEjecutados = new ArrayList<>();
        List<Object> params = new ArrayList<>();

        ResultSet rsStub = (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> true;
                    case "getLong" -> 5L;
                    default -> null;
                }
        );

        PreparedStatement psStub = (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "setString", "setInt", "setLong" -> {
                        params.add(args[1]);
                        yield null;
                    }
                    case "executeQuery" -> rsStub;
                    case "executeUpdate" -> 1;
                    default -> 0;
                }
        );

        Connection connStub = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "prepareStatement" -> {
                        sqlEjecutados.add((String) args[0]);
                        yield psStub;
                    }
                    case "getAutoCommit" -> true;
                    default -> null;
                }
        );

        ReservaDAO dao = new ReservaDAOImpl();
        boolean ok = dao.actualizarEstado(connStub, 42, "SENTADA");
        assertTrue(ok);
        assertTrue(sqlEjecutados.stream().anyMatch(s -> s.contains("SET m.estado = 'OCUPADA'")));
        assertTrue(params.contains(42));

        ReservasService service = new ReservasService(dao, (MesaDAO) null);
        ReservaMesa reservaOtroDia = new ReservaMesa(5L, "Luis", "999111222",
                LocalDate.of(2026, 6, 16), LocalTime.of(20, 0), 2, "");
        reservaOtroDia.setIdReserva(42);
        assertThrows(IllegalStateException.class,
                () -> service.sentarReserva(reservaOtroDia, true, LocalDateTime.of(2026, 6, 15, 19, 0)));
    }
}
