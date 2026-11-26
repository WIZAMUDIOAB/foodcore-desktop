package com.foodcore.offline;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.dto.OfflineOrderPayloadDTO;
import com.foodcore.util.JsonMapperProvider;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Repositorio SQLite local para caché de catálogo/mesas y persistencia cifrada del patrón Outbox.
 */
final class SqliteOutboxRepository {

    record OutboxItem(int idOutbox, int idPedidoLocal, String idempotencyKey, String payloadJson, int intentos) {
    }

    void sincronizarCatalogoLocal(Connection remoteConn, Connection localConn) throws SQLException {
        Objects.requireNonNull(remoteConn, "remoteConn no puede ser nulo");
        Objects.requireNonNull(localConn, "localConn no puede ser nulo");

        try (PreparedStatement psDeactProd = localConn.prepareStatement(
                "UPDATE item_vendible SET activo = 0, disponible = 0")) {
            psDeactProd.executeUpdate();
        }

        String sqlProd = "SELECT p.id_producto, p.codigo, p.nombre, p.precio_venta, p.id_categoria, "
                + "c.nombre AS cat_nombre, p.disponible, p.activo "
                + "FROM producto p LEFT JOIN categoria c ON p.id_categoria = c.id_categoria WHERE p.activo = 1";
        try (PreparedStatement stRemote = remoteConn.prepareStatement(sqlProd);
             ResultSet rsRemote = stRemote.executeQuery();
             PreparedStatement psLocal = localConn.prepareStatement(
                     "INSERT OR REPLACE INTO item_vendible "
                             + "(id_producto, codigo, nombre, precio_venta, id_categoria, nombre_categoria, disponible, activo) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            while (rsRemote.next()) {
                BigDecimal precioVenta = rsRemote.getBigDecimal("precio_venta");
                psLocal.setInt(1, rsRemote.getInt("id_producto"));
                psLocal.setString(2, rsRemote.getString("codigo"));
                psLocal.setString(3, rsRemote.getString("nombre"));
                psLocal.setString(4, SqliteMoneyCodec.encode(precioVenta));
                psLocal.setInt(5, rsRemote.getInt("id_categoria"));
                psLocal.setString(6, rsRemote.getString("cat_nombre"));
                psLocal.setInt(7, rsRemote.getInt("disponible"));
                psLocal.setInt(8, rsRemote.getInt("activo"));
                psLocal.addBatch();
            }
            psLocal.executeBatch();
        }

        try (PreparedStatement psDeactMesa = localConn.prepareStatement("UPDATE mesa SET activo = 0")) {
            psDeactMesa.executeUpdate();
        }

        try (PreparedStatement stRemote = remoteConn.prepareStatement(
                "SELECT id_mesa, numero, estado, activo FROM mesa WHERE activo = 1");
             ResultSet rsRemote = stRemote.executeQuery();
             PreparedStatement psLocal = localConn.prepareStatement(
                     "INSERT OR REPLACE INTO mesa (id_mesa, numero, estado, activo) VALUES (?, ?, ?, ?)")) {
            while (rsRemote.next()) {
                psLocal.setInt(1, rsRemote.getInt("id_mesa"));
                psLocal.setString(2, rsRemote.getString("numero"));
                psLocal.setString(3, rsRemote.getString("estado"));
                psLocal.setInt(4, rsRemote.getInt("activo"));
                psLocal.addBatch();
            }
            psLocal.executeBatch();
        }
    }

    int guardarPedidoYOutbox(Connection conn, Pedido pedido, List<DetallePedido> detalles, String cryptoKey)
            throws SQLException {
        Objects.requireNonNull(conn, "conn no puede ser nulo");
        if (pedido == null) {
            throw new IllegalArgumentException("El pedido offline no puede ser nulo.");
        }
        if (pedido.getIdUsuario() <= 0) {
            throw new IllegalArgumentException("Se requiere un idUsuario > 0 válido para registrar pedido offline.");
        }
        if (detalles == null || detalles.isEmpty()) {
            throw new IllegalArgumentException("El pedido offline debe incluir al menos un detalle.");
        }
        String idemKey = pedido.getIdempotencyKey();
        if (idemKey == null || idemKey.isBlank()) {
            idemKey = UUID.randomUUID().toString();
            pedido.setIdempotencyKey(idemKey);
        }

        String sqlPed = "INSERT INTO pedido (id_usuario, numero_mesa, tipo_pedido, cliente_nombre, "
                + "cliente_telefono, cliente_direccion, cliente_referencia, costo_envio, total, estado, idempotency_key) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        int idPedidoLocal;
        try (PreparedStatement ps = conn.prepareStatement(sqlPed, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, pedido.getIdUsuario());
            ps.setString(2, pedido.getNumeroMesa() != null ? pedido.getNumeroMesa() : "DELIVERY");
            ps.setString(3, pedido.getTipoPedido() != null ? pedido.getTipoPedido() : "MESA");
            ps.setString(4, OfflineCryptoService.encrypt(cryptoKey, pedido.getClienteNombre()));
            ps.setString(5, OfflineCryptoService.encrypt(cryptoKey, pedido.getClienteTelefono()));
            ps.setString(6, OfflineCryptoService.encrypt(cryptoKey, pedido.getClienteDireccion()));
            ps.setString(7, OfflineCryptoService.encrypt(cryptoKey, pedido.getClienteReferencia()));
            ps.setString(8, SqliteMoneyCodec.encode(pedido.getCostoEnvio()));
            ps.setString(9, SqliteMoneyCodec.encode(pedido.getTotal()));
            ps.setString(10, pedido.getEstado() != null ? pedido.getEstado() : "REGISTRADO");
            ps.setString(11, idemKey);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    idPedidoLocal = rs.getInt(1);
                } else {
                    throw new SQLException("No se pudo obtener el ID local del pedido generado.");
                }
            }
        }

        String sqlDet = "INSERT INTO detalle_pedido "
                + "(id_pedido_local, id_producto, nombre_producto, cantidad, precio_unitario, subtotal, notas_preparacion) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sqlDet)) {
            for (DetallePedido dp : detalles) {
                ps.setInt(1, idPedidoLocal);
                ps.setInt(2, dp.getIdProducto());
                ps.setString(3, dp.getNombreProducto());
                ps.setInt(4, dp.getCantidad());
                ps.setString(5, SqliteMoneyCodec.encode(dp.getPrecioUnitario()));
                ps.setString(6, SqliteMoneyCodec.encode(dp.getSubtotal()));
                ps.setString(7, dp.getNotasPreparacion());
                ps.addBatch();
            }
            ps.executeBatch();
        }

        OfflineOrderPayloadDTO payload = new OfflineOrderPayloadDTO(pedido, detalles);
        String payloadJson;
        try {
            payloadJson = JsonMapperProvider.getMapper().writeValueAsString(payload);
        } catch (JsonProcessingException jpe) {
            throw new SQLException("Error serializando payload offline outbox.", jpe);
        }
        String payloadCifrado = OfflineCryptoService.encrypt(cryptoKey, payloadJson);
        String sqlOutbox = "INSERT INTO outbox_sync (id_pedido_local, idempotency_key, payload_json, estado) "
                + "VALUES (?, ?, ?, 'PENDIENTE')";
        try (PreparedStatement ps = conn.prepareStatement(sqlOutbox)) {
            ps.setInt(1, idPedidoLocal);
            ps.setString(2, idemKey);
            ps.setString(3, payloadCifrado);
            ps.executeUpdate();
        }
        return idPedidoLocal;
    }

    List<OutboxItem> listarPendientes(Connection conn, int limite) throws SQLException {
        String sqlSelect = "SELECT id_outbox, id_pedido_local, idempotency_key, payload_json, intentos "
                + "FROM outbox_sync WHERE estado = 'PENDIENTE' ORDER BY id_outbox ASC LIMIT ?";
        List<OutboxItem> pendientes = new ArrayList<>();
        try (PreparedStatement st = conn.prepareStatement(sqlSelect)) {
            st.setInt(1, limite);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    pendientes.add(new OutboxItem(
                            rs.getInt("id_outbox"),
                            rs.getInt("id_pedido_local"),
                            rs.getString("idempotency_key"),
                            rs.getString("payload_json"),
                            rs.getInt("intentos")
                    ));
                }
            }
        }
        return pendientes;
    }

    void marcarErrorORechazado(Connection conn, int idOutbox, int idPedidoLocal, String nuevoEstado,
                               int nuevosIntentos, String errorMsg, boolean rechazarDefinitivo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE outbox_sync SET estado = ?, intentos = ?, ultimo_error = ?, "
                        + "updated_at = datetime('now', 'localtime') WHERE id_outbox = ?")) {
            ps.setString(1, nuevoEstado);
            ps.setInt(2, nuevosIntentos);
            ps.setString(3, errorMsg);
            ps.setInt(4, idOutbox);
            ps.executeUpdate();
        }
        if (rechazarDefinitivo) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE pedido SET estado = 'RECHAZADO' WHERE id_pedido_local = ?")) {
                ps.setInt(1, idPedidoLocal);
                ps.executeUpdate();
            }
        }
    }

    void eliminarRegistroSincronizado(Connection conn, int idOutbox, int idPedidoLocal) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM outbox_sync WHERE id_outbox = ? OR estado = 'SINCRONIZADO'")) {
            ps.setInt(1, idOutbox);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM detalle_pedido WHERE id_pedido_local = ?")) {
            ps.setInt(1, idPedidoLocal);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM pedido WHERE id_pedido_local = ? "
                        + "AND NOT EXISTS (SELECT 1 FROM outbox_sync o WHERE o.id_pedido_local = pedido.id_pedido_local)")) {
            ps.setInt(1, idPedidoLocal);
            ps.executeUpdate();
        }
    }

    int purgarRegistrosSincronizados(Connection conn) throws SQLException {
        int purgados;
        try (PreparedStatement psOut = conn.prepareStatement(
                "DELETE FROM outbox_sync WHERE estado = 'SINCRONIZADO'")) {
            purgados = psOut.executeUpdate();
        }
        try (PreparedStatement psDet = conn.prepareStatement(
                "DELETE FROM detalle_pedido WHERE id_pedido_local NOT IN (SELECT id_pedido_local FROM outbox_sync)")) {
            psDet.executeUpdate();
        }
        try (PreparedStatement psPed = conn.prepareStatement(
                "DELETE FROM pedido WHERE id_pedido_local NOT IN (SELECT id_pedido_local FROM outbox_sync)")) {
            psPed.executeUpdate();
        }
        return purgados;
    }

    int contarPendientes(Connection conn) throws SQLException {
        try (PreparedStatement st = conn.prepareStatement(
                "SELECT COUNT(*) FROM outbox_sync WHERE estado = 'PENDIENTE'");
             ResultSet rs = st.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }
}
