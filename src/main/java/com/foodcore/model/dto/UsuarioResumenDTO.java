package com.foodcore.model.dto;

/**
 * Vista resumida de usuario para la tabla administrativa de gestión de accesos.
 */
public record UsuarioResumenDTO(
        int idUsuario,
        String username,
        String nombreCompleto,
        String rol,
        boolean cambioRequerido,
        boolean activo,
        boolean pinConfigurado,
        boolean totpHabilitado) {
}
