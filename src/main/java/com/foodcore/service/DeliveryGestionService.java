package com.foodcore.service;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.foodcore.dao.ComboDAO;
import com.foodcore.dao.PedidoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.ComboDAOImpl;
import com.foodcore.dao.impl.PedidoDAOImpl;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Combo;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.Producto;
import com.foodcore.net.ServidorSockets;
import com.foodcore.security.ActorContext;
import com.foodcore.tx.TransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.FormatoPersonalizacionUtil;
import com.foodcore.util.JsonMapperProvider;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Servicio de coordinación para el Tablero de Entregas y Delivery
 * (SPEC-FOODCORE-v1.3-ENTERPRISE §3.3). Registra pedidos con selección real de catálogo
 * y difunde las comandas DELIVERY al KDS.
 */
public class DeliveryGestionService {

    private static final Logger LOGGER = Logger.getLogger(DeliveryGestionService.class.getName());
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final String PREFIJO_MESA_DELIVERY = "DL-";
    private static final int MODULO_NUMERO_MESA = 10000;

    public record ItemCatalogoDelivery(
            int idProducto,
            Integer idCombo,
            String nombre,
            BigDecimal precio,
            String descripcionComponentes) {

        public BigDecimal precioNormalizado() {
            return precio != null
                    ? precio.setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        @Override
        public String toString() {
            String pref = idCombo != null ? "[Combo] " : "";
            return pref + (nombre != null ? nombre : "") + " — S/ " + precioNormalizado();
        }
    }

    public record ItemDeliverySolicitud(
            int idProducto,
            Integer idCombo,
            String nombreProducto,
            int cantidad,
            BigDecimal precioUnitario,
            String notasPreparacion,
            String comboComponentesTexto) {

        public BigDecimal subtotal() {
            BigDecimal unit = precioUnitario != null
                    ? precioUnitario.setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            return unit.multiply(BigDecimal.valueOf(Math.max(1, cantidad))).setScale(2, RoundingMode.HALF_UP);
        }
    }

    private final PedidoDAO pedidoDAO;
    private final ProductoDAO productoDAO;
    private final ComboDAO comboDAO;
    private final ComboService comboService;
    private final ConnectionSupplier connectionSupplier;
    private final TransactionManager transactionManager;
    private final Consumer<ObjectNode> kdsBroadcaster;

    public DeliveryGestionService() {
        this(new PedidoDAOImpl(), new ProductoDAOImpl(), new ComboDAOImpl(),
                null, ConexionBD::getConnection,
                msg -> ServidorSockets.getInstance().emitirMensaje(msg));
    }

    public DeliveryGestionService(PedidoDAO pedidoDAO, ConnectionSupplier connectionSupplier) {
        this(pedidoDAO, new ProductoDAOImpl(), new ComboDAOImpl(),
                null, connectionSupplier,
                msg -> ServidorSockets.getInstance().emitirMensaje(msg));
    }

    public DeliveryGestionService(
            PedidoDAO pedidoDAO,
            ProductoDAO productoDAO,
            ComboService comboService,
            ConnectionSupplier connectionSupplier,
            Consumer<ObjectNode> kdsBroadcaster) {
        this(pedidoDAO, productoDAO, new ComboDAOImpl(),
                comboService, connectionSupplier, kdsBroadcaster);
    }

    public DeliveryGestionService(
            PedidoDAO pedidoDAO,
            ProductoDAO productoDAO,
            ComboDAO comboDAO,
            ComboService comboService,
            ConnectionSupplier connectionSupplier,
            Consumer<ObjectNode> kdsBroadcaster) {
        this.pedidoDAO = Objects.requireNonNull(pedidoDAO, "PedidoDAO requerido");
        this.productoDAO = Objects.requireNonNull(productoDAO, "ProductoDAO requerido");
        this.comboDAO = comboDAO != null ? comboDAO : new ComboDAOImpl();
        this.comboService = comboService;
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
        this.transactionManager = new JdbcTransactionManager(this.connectionSupplier);
        this.kdsBroadcaster = kdsBroadcaster != null
                ? kdsBroadcaster : msg -> ServidorSockets.getInstance().emitirMensaje(msg);
    }

    /**
     * Lista platillos disponibles y combos activos para armar pedidos Delivery desde el catálogo real.
     */
    public List<ItemCatalogoDelivery> listarCatalogoDelivery() throws SQLException {
        Map<Integer, ItemCatalogoDelivery> catalogoPorProducto = new LinkedHashMap<>();
        List<Combo> combosDesdeDao = null;
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                return List.of();
            }
            List<Producto> productos = productoDAO.listarProductosDisponibles(conn);
            if (productos != null) {
                for (Producto p : productos) {
                    if (p != null && p.getIdProducto() > 0 && p.getPrecioVenta() != null) {
                        catalogoPorProducto.put(p.getIdProducto(), new ItemCatalogoDelivery(
                                p.getIdProducto(), null, p.getNombre(), p.getPrecioVenta(), null));
                    }
                }
            }
            if (comboService == null) {
                combosDesdeDao = comboDAO.listarCombosActivos(conn);
            }
        }

        List<Combo> combos = comboService != null ? comboService.listarCombosActivos() : combosDesdeDao;
        if (combos != null) {
            for (Combo c : combos) {
                if (c == null || !c.isActivo()) {
                    continue;
                }
                int idProdBase = resolverProductoBaseCombo(c);
                if (idProdBase <= 0) {
                    continue;
                }
                String desc = FormatoPersonalizacionUtil.formatearDesgloseComboMultilinea(c.getDetalles());
                catalogoPorProducto.put(idProdBase, new ItemCatalogoDelivery(
                        idProdBase,
                        c.getIdCombo(),
                        c.getNombre(),
                        c.getPrecioComboNormalizado(),
                        desc));
            }
        }
        return List.copyOf(catalogoPorProducto.values());
    }

    private static int resolverProductoBaseCombo(Combo combo) {
        if (combo.getIdProducto() != null && combo.getIdProducto() > 0) {
            return combo.getIdProducto();
        }
        if (combo.getDetalles() != null && !combo.getDetalles().isEmpty()) {
            return combo.getDetalles().get(0).getIdProducto();
        }
        return 0;
    }

    /**
     * Calcula el total del pedido Delivery sumando ítems seleccionados más costo de envío.
     */
    public static BigDecimal calcularTotalDelivery(List<ItemDeliverySolicitud> items, BigDecimal costoEnvio) {
        BigDecimal total = costoEnvio != null
                ? costoEnvio.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (items != null) {
            for (ItemDeliverySolicitud item : items) {
                if (item != null && item.cantidad() > 0) {
                    total = total.add(item.subtotal());
                }
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Lista los pedidos DELIVERY más recientes (máximo {@code limite} filas).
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
     * Registra un pedido DELIVERY con sus detalles seleccionados en una transacción ACID
     * y lo despacha automáticamente a Cocina (KDS) con canal DELIVERY y datos del cliente.
     */
    public Pedido registrarDeliveryConItems(
            String nombre,
            String telefono,
            String direccion,
            String referencia,
            BigDecimal costoEnvio,
            List<ItemDeliverySolicitud> items) throws SQLException {
        if (nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("El nombre del cliente es obligatorio.");
        }
        if (direccion == null || direccion.isBlank()) {
            throw new IllegalArgumentException("La dirección de entrega es obligatoria.");
        }
        if (costoEnvio == null || costoEnvio.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("El costo de envío no puede ser nulo ni negativo.");
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Seleccione al menos un platillo o combo para el pedido Delivery.");
        }

        List<ItemDeliverySolicitud> itemsValidados = new ArrayList<>();
        for (ItemDeliverySolicitud item : items) {
            if (item == null || item.idProducto() <= 0 || item.cantidad() <= 0) {
                throw new IllegalArgumentException("Cada ítem del Delivery debe tener producto válido y cantidad >= 1.");
            }
            if (item.precioUnitario() == null || item.precioUnitario().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("El precio unitario de los platillos no puede ser negativo.");
            }
            itemsValidados.add(item);
        }

        int actorId = ActorContext.requireSessionUserId("deliveryGestion.registrarDeliveryConItems");
        BigDecimal envioNorm = costoEnvio.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalCalculado = calcularTotalDelivery(itemsValidados, envioNorm);
        String numeroMesa = PREFIJO_MESA_DELIVERY + (System.currentTimeMillis() % MODULO_NUMERO_MESA);

        Pedido pedido = new Pedido();
        pedido.setIdUsuario(actorId);
        pedido.setIdUsuarioCreador(actorId);
        pedido.setNumeroMesa(numeroMesa);
        pedido.setTipoPedido("DELIVERY");
        pedido.setEstado("EN_COCINA");
        pedido.setClienteNombre(nombre.trim());
        pedido.setClienteTelefono(telefono != null ? telefono.trim() : "");
        pedido.setClienteDireccion(direccion.trim());
        pedido.setClienteReferencia(referencia != null ? referencia.trim() : "");
        pedido.setCostoEnvio(envioNorm);
        pedido.setTotal(totalCalculado);
        pedido.setIdempotencyKey(UUID.randomUUID().toString());
        pedido.setFechaHora(LocalDateTime.now(ZONA_LIMA));

        List<DetallePedido> detallesInsertados;
        try {
            detallesInsertados = transactionManager.executeChecked(conn -> {
                if (conn == null) {
                    throw new SQLException("El DataSource HikariCP no ha podido inicializarse.");
                }
                int idPedido = pedidoDAO.insertarPedidoDelivery(conn, pedido);
                pedido.setIdPedido(idPedido);

                List<DetallePedido> insertados = new ArrayList<>();
                LocalDateTime enviadoEn = LocalDateTime.now(ZONA_LIMA);
                for (ItemDeliverySolicitud req : itemsValidados) {
                    DetallePedido dp = new DetallePedido();
                    dp.setIdPedido(idPedido);
                    dp.setIdProducto(req.idProducto());
                    dp.setNombreProducto(req.nombreProducto());
                    dp.setNumeroMesa(numeroMesa);
                    dp.setTipoPedido("DELIVERY");
                    dp.setClienteNombre(pedido.getClienteNombre());
                    dp.setCantidad(req.cantidad());
                    dp.setPrecioUnitario(req.precioUnitario().setScale(2, RoundingMode.HALF_UP));
                    dp.setSubtotal(req.subtotal());
                    dp.setNotasPreparacion(req.notasPreparacion() != null ? req.notasPreparacion() : "");
                    dp.setEstadoCocina("PENDIENTE");
                    dp.setEnviadoEn(enviadoEn);
                    if (req.idCombo() != null && req.idCombo() > 0) {
                        dp.setIdCombo(req.idCombo());
                    }
                    if (req.comboComponentesTexto() != null && !req.comboComponentesTexto().isBlank()) {
                        dp.setComboComponentesTexto(req.comboComponentesTexto());
                    }
                    int idDetalle = pedidoDAO.insertarDetallePedido(conn, dp);
                    dp.setIdDetallePedido(idDetalle);
                    insertados.add(dp);
                }
                return insertados;
            });
        } catch (NegocioException ex) {
            throw new SQLException(ex.getMessage(), ex);
        }

        pedido.setDetalles(detallesInsertados);
        difundirPedidoDeliveryAKds(pedido, detallesInsertados);
        return pedido;
    }

    private void difundirPedidoDeliveryAKds(Pedido pedido, List<DetallePedido> detalles) {
        try {
            ObjectNode json = JsonMapperProvider.getMapper().createObjectNode();
            json.put("accion", "NUEVA_COMANDA");
            json.put("idPedido", pedido.getIdPedido());
            json.put("numeroComanda", "DLV-" + pedido.getIdPedido());
            json.put("mesa", pedido.getNumeroMesa());
            json.put("tipoPedido", "DELIVERY");
            json.put("canal", "DELIVERY");
            json.put("clienteNombre", pedido.getClienteNombre());

            ArrayNode itemsArr = json.putArray("items");
            for (DetallePedido d : detalles) {
                ObjectNode item = itemsArr.addObject();
                item.put("idDetallePedido", d.getIdDetallePedido());
                item.put("producto", d.getNombreProducto() != null ? d.getNombreProducto() : "");
                if (d.getIdCombo() != null && d.getIdCombo() > 0) {
                    item.put("idCombo", d.getIdCombo());
                }
                if (d.getComboComponentesTexto() != null && !d.getComboComponentesTexto().isBlank()) {
                    item.put("componentes", d.getComboComponentesTexto());
                }
                item.put("cantidad", d.getCantidad());
                item.put("notas", d.getNotasPreparacion() != null ? d.getNotasPreparacion() : "");
            }
            kdsBroadcaster.accept(json);
        } catch (RuntimeException ex) {
            LOGGER.log(Level.FINE, "Aviso emitiendo pedido DELIVERY hacia KDS", ex);
        }
    }

    /**
     * Registra un pedido delivery rápido heredado (para compatibilidad de pruebas existentes).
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
