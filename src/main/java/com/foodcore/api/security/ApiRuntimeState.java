package com.foodcore.api.security;

import io.javalin.http.Context;

/**
 * Contrato mínimo de respuesta de error para el filtro de seguridad HTTP,
 * evitando acoplar {@code com.foodcore.api.security} a {@code com.foodcore.api.ApiState}.
 */
public interface ApiRuntimeState {

    /**
     * Escribe una respuesta de error JSON estandarizada en el contexto Javalin.
     */
    void responderError(Context ctx, int status, String mensaje);
}
