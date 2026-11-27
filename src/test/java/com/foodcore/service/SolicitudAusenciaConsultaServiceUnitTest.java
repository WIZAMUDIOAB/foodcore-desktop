package com.foodcore.service;

import com.foodcore.dao.SolicitudAusenciaDAO;
import com.foodcore.model.SolicitudAusencia;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias puras para {@link SolicitudAusenciaConsultaService} (PR-46 / F-TEST-037).
 */
class SolicitudAusenciaConsultaServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                SolicitudAusenciaConsultaServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Lista todas las solicitudes para gerente y solo las propias para colaborador")
    void debeFiltrarSegunRolGerenteOColaborador() throws Exception {
        SolicitudAusencia s1 = new SolicitudAusencia();
        s1.setIdUsuario(10);
        SolicitudAusencia s2 = new SolicitudAusencia();
        s2.setIdUsuario(20);

        SolicitudAusenciaDAO dao = (SolicitudAusenciaDAO) Proxy.newProxyInstance(
                SolicitudAusenciaDAO.class.getClassLoader(),
                new Class<?>[]{SolicitudAusenciaDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listarTodas" -> List.of(s1, s2);
                    case "listarPorUsuario" -> ((Integer) args[1]) == 10 ? List.of(s1) : List.of();
                    default -> List.of();
                });

        SolicitudAusenciaConsultaService service = new SolicitudAusenciaConsultaService(
                dao, SolicitudAusenciaConsultaServiceUnitTest::dummyConnection);

        assertEquals(2, service.listarSolicitudes(true, 10).size());
        assertEquals(1, service.listarSolicitudes(false, 10).size());
        assertEquals(0, service.listarSolicitudes(false, 99).size());
    }

    @Test
    @DisplayName("Propaga SQLException cuando el DAO falla")
    void debePropagarSqlException() {
        SolicitudAusenciaDAO failDao = (SolicitudAusenciaDAO) Proxy.newProxyInstance(
                SolicitudAusenciaDAO.class.getClassLoader(),
                new Class<?>[]{SolicitudAusenciaDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("Error consultando solicitudes");
                });
        SolicitudAusenciaConsultaService service = new SolicitudAusenciaConsultaService(
                failDao, SolicitudAusenciaConsultaServiceUnitTest::dummyConnection);
        assertThrows(SQLException.class, () -> service.listarSolicitudes(true, 1));
    }
}
