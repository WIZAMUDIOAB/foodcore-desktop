package com.foodcore.dao;

import com.foodcore.model.Comanda;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.Pedido;
import com.foodcore.model.dto.MesaBloqueadaDTO;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface PedidoDAO {
    int crearPedido(Connection conn, Pedido pedido) throws SQLException;
    Optional<Pedido> buscarPorIdempotencyKey(Connection conn, String idempotencyKey) throws SQLException;
    Optional<Pedido> obtenerPorId(Connection conn, int idPedido) throws SQLException;
    int insertarDetallePedido(Connection conn, DetallePedido detalle) throws SQLException;
    int crearComanda(Connection conn, Comanda comanda) throws SQLException;
    List<Pedido> listarPedidosActivos(Connection conn) throws SQLException;
    List<Pedido> listarPedidosPendientesCocina(Connection conn) throws SQLException;
    List<Pedido> buscarPorEstado(Connection conn, String estado) throws SQLException;
    List<Pedido> buscarPorEstadoYFechas(Connection conn, String estado, LocalDateTime desde, LocalDateTime hasta) throws SQLException;
    List<DetallePedido> listarDetallesPorPedido(Connection conn, int idPedido) throws SQLException;
    List<DetallePedido> listarItemsPendientesCocina(Connection conn) throws SQLException;
    List<DetallePedido> listarItemsPendientesCocinaPorPedido(Connection conn, int idPedido) throws SQLException;
    boolean tieneItemsPendientesCocina(Connection conn, int idPedido) throws SQLException;
    String obtenerEstadoCocinaDetalle(Connection conn, int idDetallePedido) throws SQLException;
    void actualizarEstadoPedido(Connection conn, int idPedido, String nuevoEstado) throws SQLException;
    void actualizarEstadoDetalleCocina(Connection conn, int idDetallePedido, String nuevoEstado) throws SQLException;
    void actualizarPrioridadesCocina(Connection conn, List<Integer> idsDetalleOrdenDescendente) throws SQLException;
    void actualizarEstadoComanda(Connection conn, int idComanda, String nuevoEstado) throws SQLException;
    void actualizarEstadoMesaConVersion(Connection conn, long idMesa, String nuevoEstado, int versionEsperada) throws SQLException;
    BigDecimal calcularTotalPedido(Connection conn, int idPedido) throws SQLException;
    Optional<Pedido> buscarPedidoActivoPorMesa(Connection conn, long idMesa) throws SQLException;
    Optional<Pedido> buscarPedidoActivoPorNumeroMesa(Connection conn, String numeroMesa) throws SQLException;
    void moverPedidoAMesa(Connection conn, int idPedido, long idMesaDestino, String numeroMesaDestino) throws SQLException;
    Optional<String> obtenerNumeroMesaPorId(Connection conn, long idMesa) throws SQLException;
    void actualizarEstadoMesaDirecto(Connection conn, long idMesa, String estado, Integer idPedidoActual) throws SQLException;
    Map<String, BigDecimal> obtenerTotalesPedidosActivosPorMesa(Connection conn) throws SQLException;
    Map<Integer, List<DetallePedido>> listarDetallesPedidosActivosAgrupados(Connection conn) throws SQLException;
    List<Pedido> listarPedidosDeliveryRecientes(Connection conn, int limite) throws SQLException;
    int insertarPedidoDelivery(Connection conn, Pedido pedido) throws SQLException;
    void registrarDeliveryRapido(Connection conn, int idUsuario, String numeroMesa, String nombre, String telefono,
                                 String direccion, String referencia, BigDecimal costoEnvio, BigDecimal total,
                                 String idempotencyKey) throws SQLException;
    void actualizarEstadoYRepartidor(Connection conn, int idPedido, String nuevoEstado, String repartidor) throws SQLException;
    List<MesaBloqueadaDTO> bloquearMesasPorIdsOrdenados(Connection conn, int idMesaA, int idMesaB) throws SQLException;
}
