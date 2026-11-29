package com.foodcore.events;

import com.foodcore.model.OutboxEvento;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Contrato de repositorio transaccional de eventos de salida {@code outbox_evento}
 * según SPEC-FOODCORE-v1.0 (§11; REMEDIATION R-13, R-02.6).
 */
public interface OutboxRepository {

    /**
     * Resuelve el proveedor JDBC configurado vía {@link ServiceLoader}.
     */
    static OutboxRepository defaultInstance() {
        return ServiceLoader.load(OutboxRepository.class)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No se encontró proveedor SPI para OutboxRepository"));
    }

    long insertar(Connection conn, String tipoEvento, String payloadJson) throws SQLException;

    long insertar(Connection conn, OutboxEvento evento) throws SQLException;

    List<OutboxEvento> listarPendientesParaDespacho(Connection conn) throws SQLException;

    List<OutboxEvento> listarTodosPendientes(Connection conn) throws SQLException;

    Optional<OutboxEvento> obtenerPorId(Connection conn, long idEvento) throws SQLException;

    void marcarEnviado(Connection conn, long idEvento) throws SQLException;

    void registrarIntentoFallido(
            Connection conn,
            long idEvento,
            int nuevoIntento,
            long segundosBackoff,
            boolean marcarFallido) throws SQLException;
}
