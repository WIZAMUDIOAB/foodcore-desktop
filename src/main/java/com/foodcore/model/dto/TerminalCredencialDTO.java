package com.foodcore.model.dto;

/**
 * Credencial mínima de terminal LAN (KDS/POS) recuperada desde base de datos.
 */
public record TerminalCredencialDTO(String secretoHash, boolean activo) {
}
