-- ============================================================================
-- V26__usuario_tecnico_sistema.sql — Actor técnico no interactivo 'sistema' (PR-06)
-- Garantiza integridad referencial para procesos automáticos (Delivery Webhook, Kiosco)
-- sin permitir autenticación interactiva ni fallback silencioso a admin (id=1).
-- ============================================================================

INSERT IGNORE INTO empleado (dni, nombres, apellidos, telefono, cargo, sueldo_base, fecha_ingreso, estado)
VALUES ('00000000', 'Sistema', 'FoodCore', NULL, 'Servicio Técnico', 0.00, '2026-01-01', 0);

INSERT IGNORE INTO usuario (
    id_empleado, id_rol, username, nombre_usuario, nombre_completo,
    password_hash, hash_password, codigo_rol, activo,
    intentos_fallidos, bloqueado_hasta, cambio_password_requerido, pin
)
SELECT
    e.id_empleado,
    r.id_rol,
    'sistema',
    'sistema',
    'Sistema FoodCore',
    '!DISABLED_SYSTEM_ACCOUNT!',
    NULL,
    'ADMIN',
    0,
    0,
    NULL,
    0,
    NULL
FROM empleado e
CROSS JOIN rol r
WHERE e.dni = '00000000'
  AND r.codigo_rol = 'ADMIN'
LIMIT 1;
