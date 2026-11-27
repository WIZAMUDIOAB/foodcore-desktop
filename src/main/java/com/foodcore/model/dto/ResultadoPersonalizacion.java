package com.foodcore.model.dto;

import com.foodcore.model.Producto;
import com.foodcore.model.ProductoModificador;
import com.foodcore.model.ProductoVariante;

import java.math.BigDecimal;
import java.util.List;

/**
 * Resultado inmutable confirmado por el cajero o mozo desde el selector de personalización.
 */
public record ResultadoPersonalizacion(
        Producto producto,
        ProductoVariante variante,
        List<ProductoModificador> modificadores,
        int cantidad,
        String notaEspecial,
        BigDecimal precioUnitario,
        BigDecimal subtotal) {

    public ResultadoPersonalizacion {
        producto = copiarProducto(producto);
        variante = copiarVariante(variante);
        modificadores = modificadores != null ? List.copyOf(modificadores) : List.of();
    }

    @Override
    public Producto producto() {
        return copiarProducto(producto);
    }

    @Override
    public ProductoVariante variante() {
        return copiarVariante(variante);
    }

    private static Producto copiarProducto(Producto src) {
        if (src == null) {
            return null;
        }
        Producto copia = new Producto(
                src.getIdProducto(),
                src.getIdCategoria(),
                src.getCodigo(),
                src.getNombre(),
                src.getDescripcion(),
                src.getPrecioVenta(),
                src.getCostoEstimado(),
                src.isDisponible(),
                src.getImagenUrl(),
                src.isEsMenuDelDia(),
                src.getFechaDisponibilidad());
        copia.setNombreCategoria(src.getNombreCategoria());
        copia.setEsCombo(src.isEsCombo());
        copia.setIdCombo(src.getIdCombo());
        copia.setVariantes(src.getVariantes());
        copia.setModificadores(src.getModificadores());
        copia.setComboComponentes(src.getComboComponentes());
        return copia;
    }

    private static ProductoVariante copiarVariante(ProductoVariante src) {
        if (src == null) {
            return null;
        }
        return new ProductoVariante(
                src.getIdVariante(),
                src.getIdProducto(),
                src.getNombreVariante(),
                src.getPrecioFijo(),
                src.getPrecioAdicional(),
                src.getOrden(),
                src.isActivo());
    }
}
