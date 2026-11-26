package com.foodcore.dao;

import com.foodcore.dao.impl.AsistenciaDAOImpl;
import com.foodcore.model.Asistencia;
import com.foodcore.support.MySqlIntegrationTestSupport;
import com.foodcore.util.ConexionBD;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prueba de integración JDBC MySQL para {@link AsistenciaDAOImpl} con {@link BigDecimal} (PR-04).
 */
class AsistenciaDAOImplIT {

    @BeforeEach
    void setUp() {
        MySqlIntegrationTestSupport.inicializarEntornoMySql();
    }

    @Test
    @DisplayName("PR-04 IT: registrarSalida persiste horasTrabajadas y horasExtra BigDecimal exactos en MySQL")
    void registrarSalidaPersisteBigDecimalExacto() throws Exception {
        AsistenciaDAO dao = new AsistenciaDAOImpl();
        LocalDate fecha = LocalDate.now();
        int idAsistencia = 0;

        try (Connection conn = ConexionBD.getConnection()) {
            Asistencia entrada = new Asistencia();
            entrada.setIdUsuario(2);
            entrada.setIdEmpleado(2);
            entrada.setFecha(fecha);
            entrada.setHoraEntrada(LocalDateTime.now().minusMinutes(570));
            entrada.setEstado("PRESENTE");
            entrada.setTipoMarcaje("DNI");
            idAsistencia = dao.registrarEntrada(conn, entrada);
            assertTrue(idAsistencia > 0);

            boolean ok = dao.registrarSalida(
                    conn,
                    idAsistencia,
                    LocalDateTime.now(),
                    new BigDecimal("19.995"),
                    new BigDecimal("11.995"));
            assertTrue(ok);

            List<Asistencia> lista = dao.listarPorFecha(conn, fecha);
            final int idRef = idAsistencia;
            Optional<Asistencia> rec = lista.stream()
                    .filter(a -> a.getIdAsistencia() == idRef)
                    .findFirst();
            assertTrue(rec.isPresent());
            assertEquals(new BigDecimal("20.00"), rec.get().getHorasTrabajadas());
            assertEquals(new BigDecimal("12.00"), rec.get().getHorasExtra());
            assertEquals("FINALIZADO", rec.get().getEstado());
        } finally {
            if (idAsistencia > 0) {
                try (Connection conn = ConexionBD.getConnection();
                     PreparedStatement ps = conn.prepareStatement("DELETE FROM asistencia WHERE id_asistencia = ?")) {
                    ps.setInt(1, idAsistencia);
                    ps.executeUpdate();
                }
            }
        }
    }
}
