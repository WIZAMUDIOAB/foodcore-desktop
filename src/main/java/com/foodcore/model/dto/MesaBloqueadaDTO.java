package com.foodcore.model.dto;

/**
 * Proyección de una mesa bloqueada pesimistamente ({@code FOR UPDATE}) para transferencias atómicas.
 */
public record MesaBloqueadaDTO(int idMesa, String numero, String estado) {
}
