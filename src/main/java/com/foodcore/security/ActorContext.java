package com.foodcore.security;

import com.foodcore.model.Usuario;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.OptionalInt;

/**
 * Validación explícita del actor que ejecuta operaciones mutantes y resolución del actor técnico
 * no interactivo {@code sistema} (PR-06 / F-ARCH-041).
 * Prohíbe reemplazar sesiones ausentes o identificadores inválidos con {@code idUsuario = 1}.
 */
public final class ActorContext {

    public static final String SYSTEM_USERNAME = "sistema";

    private ActorContext() {
    }

    public static int requireUserId(int idUsuario, String contexto) {
        if (idUsuario <= 0) {
            throw new IllegalStateException(
                    "Actor usuario inválido (" + idUsuario + ") para operación: " + normalizarContexto(contexto));
        }
        return idUsuario;
    }

    public static long requireUserId(long idUsuario, String contexto) {
        if (idUsuario <= 0L) {
            throw new IllegalStateException(
                    "Actor usuario inválido (" + idUsuario + ") para operación: " + normalizarContexto(contexto));
        }
        return idUsuario;
    }

    public static OptionalInt currentSessionUserId() {
        Usuario usr = SesionManager.getUsuarioActual();
        if (usr != null && usr.getIdUsuario() > 0) {
            return OptionalInt.of(usr.getIdUsuario());
        }
        SesionUsuario sesion = SesionManager.getSesionActiva();
        if (sesion != null && sesion.getIdUsuario() > 0 && sesion.getIdUsuario() <= Integer.MAX_VALUE) {
            return OptionalInt.of((int) sesion.getIdUsuario());
        }
        return OptionalInt.empty();
    }

    public static int requireSessionUserId(String contexto) {
        return currentSessionUserId().orElseThrow(() -> new IllegalStateException(
                "Sesión de usuario autenticada requerida para operación: " + normalizarContexto(contexto)));
    }

    public static String requireSessionUsername(String contexto) {
        Usuario usr = SesionManager.getUsuarioActual();
        if (usr != null && usr.getUsername() != null && !usr.getUsername().isBlank()) {
            return usr.getUsername().trim();
        }
        SesionUsuario sesion = SesionManager.getSesionActiva();
        if (sesion != null && sesion.getNombreCompleto() != null && !sesion.getNombreCompleto().isBlank()) {
            return sesion.getNombreCompleto().trim();
        }
        throw new IllegalStateException(
                "Sesión de usuario autenticada requerida para identificar usuario en: " + normalizarContexto(contexto));
    }

    public static int resolveSystemActorId(Connection conn) throws SQLException {
        if (conn == null) {
            throw new IllegalStateException("Conexión obligatoria para resolver actor técnico '" + SYSTEM_USERNAME + "'.");
        }
        String sql = "SELECT id_usuario FROM usuario WHERE username = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, SYSTEM_USERNAME);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int id = rs.getInt("id_usuario");
                    if (id > 0) {
                        return id;
                    }
                }
            }
        }
        throw new IllegalStateException(
                "Actor técnico '" + SYSTEM_USERNAME + "' no existe en tabla usuario (ejecutar migración V26).");
    }

    private static String normalizarContexto(String contexto) {
        return (contexto == null || contexto.isBlank()) ? "operacion" : contexto.trim();
    }
}
