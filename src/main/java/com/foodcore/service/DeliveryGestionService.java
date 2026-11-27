package com.foodcore.service;

import com.foodcore.dao.PedidoDAO;
import com.foodcore.dao.impl.PedidoDAOImpl;
import com.foodcore.model.Pedido;
import com.foodcore.security.ActorContext;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Servicio de coordinación para el Tablero de Entregas y Delivery
 * (SPEC-FOODCORE-v1.3-ENTERPRISE §3.3). Delega las operaciones JDBC en {@link PedidoDAO}.
 */
public class DeliveryGestionService {

    private static final String PREFIJO_MESA_DELIVERY = "DL-";
    private static final int MODULO_NUMERO_MESA = 10000;

    private final PedidoDAO pedidoDAO;
    private final ConnectionSupplier connectionSupplier;

    public DeliveryGestionService() {
        this(new PedidoDAOImpl(), ConexionBD::getConnection);
    }

    public DeliveryGestionService(PedidoDAO pedidoDAO, ConnectionSupplier connectionSupplier) {
        this.pedidoDAO = Objects.requireNonNull(pedidoDAO, "PedidoDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    /**
     * Lista los pedidos DELIVERY más recientes (máximo {@code limite} filas).
     *
     * @param limite número máximo de pedidos a recuperar.
     * @return pedidos DELIVERY ordenados por identificador descendente; lista vacía si no hay filas.
     * @throws SQLException si falla la consulta en base de datos.
     */
    public List<Pedido> listarPedidosDeliveryRecientes(int limite) throws SQLException {
        int lim = limite > 0 ? limite : 50;
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                return List.of();
            }
            return pedidoDAO.listarPedidosDeliveryRecientes(conn, lim);
        }
    }

    /**
     * Registra un pedido delivery rápido y lo envía directamente a cocina.
     *
     * @param nombre      nombre del cliente.
     * @param telefono    teléfono / WhatsApp del cliente.
     * @param direccion   dirección de entrega.
     * @param referencia  referencia de la dirección.
     * @param costoEnvio  costo de envío (sin IGV).
     * @param total       total del pedido.
     * @throws SQLException si falla la inserción en base de datos.
     */
    public void registrarDeliveryRapido(
            String nombre,
            String telefono,
            String direccion,
            String referencia,
            BigDecimal costoEnvio,
            BigDecimal total) throws SQLException {
        if (costoEnvio == null || costoEnvio.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("El costo de envío no puede ser nulo ni negativo.");
        }
        if (total == null || total.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("El total del pedido no puede ser nulo ni negativo.");
        }
        int actorId = ActorContext.requireSessionUserId("deliveryGestion.registrarDeliveryRapido");
        String numeroMesa = PREFIJO_MESA_DELIVERY + (System.currentTimeMillis() % MODULO_NUMERO_MESA);
        String idempotencyKey = UUID.randomUUID().toString();

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("El DataSource HikariCP no ha podido inicializarse.");
            }
            pedidoDAO.registrarDeliveryRapido(
                    conn,
                    actorId,
                    numeroMesa,
                    nombre,
                    telefono,
                    direccion,
                    referencia,
                    costoEnvio,
                    total,
                    idempotencyKey);
        }
    }

    /**
     * Actualiza el estado y el repartidor asignado de un pedido.
     *
     * @param idPedido    identificador del pedido.
     * @param nuevoEstado nuevo estado del pedido.
     * @param repartidor  nombre del repartidor asignado.
     * @throws SQLException si falla la actualización en base de datos.
     */
    public void actualizarEstadoYRepartidor(int idPedido, String nuevoEstado, String repartidor) throws SQLException {
        if (idPedido <= 0) {
            throw new IllegalArgumentException("Identificador de pedido inválido: " + idPedido);
        }
        if (nuevoEstado == null || nuevoEstado.isBlank()) {
            throw new IllegalArgumentException("El nuevo estado del pedido es obligatorio.");
        }
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("El DataSource HikariCP no ha podido inicializarse.");
            }
            pedidoDAO.actualizarEstadoYRepartidor(conn, idPedido, nuevoEstado.trim(), repartidor);
        }
    }
}
