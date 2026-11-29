package com.foodcore.model.dto;

import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Venta;

import java.util.List;
import java.util.Objects;

/**
 * Resultado inmutable de la reimpresión de un comprobante histórico de venta.
 */
public record ResultadoReimpresion(
        Venta venta,
        List<DetalleVenta> detalles,
        ComprobantePago comprobante,
        List<String> lineasTicket,
        boolean impresoFisico) {

    public ResultadoReimpresion {
        Objects.requireNonNull(venta, "venta no puede ser nula");
        venta = copiarVenta(venta);
        detalles = detalles != null ? List.copyOf(detalles) : List.of();
        comprobante = copiarComprobante(comprobante);
        lineasTicket = lineasTicket != null ? List.copyOf(lineasTicket) : List.of();
    }

    @Override
    public Venta venta() {
        return copiarVenta(venta);
    }

    @Override
    public ComprobantePago comprobante() {
        return copiarComprobante(comprobante);
    }

    private static Venta copiarVenta(Venta origen) {
        if (origen == null) {
            return null;
        }
        Venta copia = new Venta(
                origen.getIdVenta(),
                origen.getIdPedido(),
                origen.getIdCaja(),
                origen.getIdUsuario(),
                origen.getIdCliente(),
                origen.getSubtotal(),
                origen.getIgv(),
                origen.getTotal(),
                origen.getMetodoPago(),
                origen.getMontoRecibido(),
                origen.getVuelto());
        copia.setFechaHora(origen.getFechaHora());
        copia.setDescuento(origen.getDescuento());
        copia.setDescuentoPuntos(origen.getDescuentoPuntos());
        copia.setPuntosACanjear(origen.getPuntosACanjear());
        copia.setAplicarFidelizacion(origen.isAplicarFidelizacion());
        copia.setEstado(origen.getEstado());
        copia.setIdempotencyKey(origen.getIdempotencyKey());
        return copia;
    }

    private static ComprobantePago copiarComprobante(ComprobantePago origen) {
        if (origen == null) {
            return null;
        }
        ComprobantePago copia = new ComprobantePago(
                origen.getIdComprobante(),
                origen.getIdVenta(),
                origen.getTipoComprobante(),
                origen.getSerie(),
                origen.getNumero(),
                origen.getDocumentoCliente(),
                origen.getNombreCliente(),
                origen.getTotal());
        copia.setFechaEmision(origen.getFechaEmision());
        return copia;
    }
}
