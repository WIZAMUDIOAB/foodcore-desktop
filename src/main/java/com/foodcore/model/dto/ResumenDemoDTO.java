package com.foodcore.model.dto;

/**
 * Conteo resumido de registros de demostración activos ({@code es_demo = 1}).
 */
public record ResumenDemoDTO(int clientes, int productos, int ventas) {

    public int total() {
        return clientes + productos + ventas;
    }
}
