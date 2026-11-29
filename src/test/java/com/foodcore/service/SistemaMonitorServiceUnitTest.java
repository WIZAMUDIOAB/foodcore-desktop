package com.foodcore.service;

import com.foodcore.dao.HealthCheckDAO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SistemaMonitorServiceUnitTest {

    @Test
    @DisplayName("capturarSnapshot consulta versión MySQL y Flyway a través de HealthCheckDAO sin SQL directo")
    void capturaSnapshotDelegaEnHealthCheckDao() {
        HealthCheckDAO healthDao = new HealthCheckDAO() {
            @Override
            public ReadinessStatus evaluarReadiness() {
                return new ReadinessStatus(true, 26);
            }

            @Override
            public ReadinessStatus evaluarReadiness(Connection conn) {
                return new ReadinessStatus(true, 26);
            }

            @Override
            public String consultarVersionMysql(Connection conn) {
                return "8.0.40";
            }

            @Override
            public String consultarUltimaMigracionFlyway(Connection conn) {
                return "V26 (usuario tecnico sistema)";
            }
        };

        Connection connStub = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> {
                    if ("isValid".equals(m.getName())) {
                        return true;
                    }
                    return m.getReturnType() == boolean.class ? false : null;
                });

        SistemaMonitorService monitor = new SistemaMonitorService(healthDao, () -> connStub);
        SistemaMonitorService.EstadoSistemaSnapshot snap = monitor.capturarSnapshot();

        assertTrue(snap.mysqlUp());
        assertEquals("8.0.40", snap.mysqlVersion());
        assertEquals("V26 (usuario tecnico sistema)", snap.flywayVersion());
        assertTrue(snap.uptimeMillis() >= 0L);
    }
}
