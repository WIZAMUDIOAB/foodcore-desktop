package com.foodcore.service;

import com.foodcore.dao.FinanzasBiDAO;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.ComparativaPeriodos;
import com.foodcore.model.EstadoResultadosReporte;
import com.foodcore.model.MargenCategoria;
import com.foodcore.model.ReporteCohortes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias puras para {@link FinanzasBiService} (PR-45 / F-TEST-038).
 */
class FinanzasBiServiceUnitTest {

    private static Connection dummyConnection() {
        return (Connection) Proxy.newProxyInstance(
                FinanzasBiServiceUnitTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> null);
    }

    @Test
    @DisplayName("Valida rangos de fechas y delega P&L, comparativa, márgenes y cohortes al DAO")
    void debeValidarRangosYDelegarConsultasBi() throws Exception {
        LocalDate ini = LocalDate.of(2026, 11, 1);
        LocalDate fin = LocalDate.of(2026, 11, 18);

        EstadoResultadosReporte pnl = new EstadoResultadosReporte(
                ini, fin, 10,
                new BigDecimal("1180.00"), new BigDecimal("1000.00"), new BigDecimal("180.00"),
                new BigDecimal("400.00"), new BigDecimal("600.00"), new BigDecimal("60.00"),
                new BigDecimal("200.00"), new BigDecimal("400.00"), new BigDecimal("40.00"),
                List.of(), List.of());

        ComparativaPeriodos comp = new ComparativaPeriodos(
                fin, new BigDecimal("500.00"), new BigDecimal("400.00"), new BigDecimal("25.00"),
                new BigDecimal("15000.00"), new BigDecimal("12000.00"), new BigDecimal("25.00"));

        MargenCategoria margen = new MargenCategoria(
                1, "Hamburguesas", 50,
                new BigDecimal("1000.00"), new BigDecimal("350.00"),
                new BigDecimal("650.00"), new BigDecimal("65.00"));

        ReporteCohortes cohortes = new ReporteCohortes(
                fin, YearMonth.of(2026, 11), 25, 10, 12, 3, true, List.of(), List.of());

        FinanzasBiDAO dao = (FinanzasBiDAO) Proxy.newProxyInstance(
                FinanzasBiDAO.class.getClassLoader(),
                new Class<?>[]{FinanzasBiDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "generarEstadoResultados" -> pnl;
                    case "obtenerComparativaPeriodos" -> comp;
                    case "calcularMargenesPorCategoria" -> List.of(margen);
                    case "generarAnalisisCohortes" -> cohortes;
                    default -> null;
                });

        FinanzasBiService service = new FinanzasBiService(dao, FinanzasBiServiceUnitTest::dummyConnection);

        assertEquals(pnl, service.generarEstadoResultados(ini, fin));
        assertEquals(comp, service.obtenerComparativaPeriodos(fin));
        assertEquals(comp, service.obtenerComparativaPeriodos(null));
        assertEquals(1, service.calcularMargenesPorCategoria(ini, fin).size());
        assertEquals(cohortes, service.generarAnalisisCohortes(fin));
        assertEquals(cohortes, service.generarAnalisisCohortes(null));

        assertThrows(NegocioException.class, () -> service.generarEstadoResultados(null, fin));
        assertThrows(NegocioException.class, () -> service.generarEstadoResultados(fin, ini));
        assertThrows(NegocioException.class, () -> service.calcularMargenesPorCategoria(ini, null));
        assertThrows(NegocioException.class, () -> service.calcularMargenesPorCategoria(fin, ini));
    }

    @Test
    @DisplayName("Propaga SQLException cuando falla la consulta analítica BI")
    void debePropagarSqlExceptionEnConsultasBi() {
        FinanzasBiDAO failDao = (FinanzasBiDAO) Proxy.newProxyInstance(
                FinanzasBiDAO.class.getClassLoader(),
                new Class<?>[]{FinanzasBiDAO.class},
                (proxy, method, args) -> {
                    throw new SQLException("Error BI");
                });
        FinanzasBiService service = new FinanzasBiService(failDao, FinanzasBiServiceUnitTest::dummyConnection);
        assertThrows(SQLException.class,
                () -> service.generarEstadoResultados(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 18)));
    }
}
