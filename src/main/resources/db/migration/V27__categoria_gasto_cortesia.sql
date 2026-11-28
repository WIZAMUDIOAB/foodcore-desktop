-- ============================================================================
-- FOODCORE ERP v5.9.0 - Gastos Operativos
-- Agrega la categoría maestra 'Cortesía' (CORTESIA) de forma idempotente.
-- ============================================================================

INSERT INTO categoria_gasto (codigo, nombre, descripcion, activo) VALUES
('CORTESIA', 'Cortesía', 'Atenciones, degustaciones y cortesías autorizadas a clientes', 1)
ON DUPLICATE KEY UPDATE
    nombre = VALUES(nombre),
    descripcion = VALUES(descripcion),
    activo = 1;
