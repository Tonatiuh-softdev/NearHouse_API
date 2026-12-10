-- Josué: permite guardar cuartos en la tabla propiedad.
-- Ejecutar UNA vez en la base de datos de Railway (después de 17_borrado_logico_anuncios.sql).
-- Solo cambia la restricción de tipo; no toca datos existentes.

ALTER TABLE propiedad DROP CONSTRAINT ck_propiedad_tipo;

ALTER TABLE propiedad ADD CONSTRAINT ck_propiedad_tipo
    CHECK (t_tipo_propiedad IN ('DEPARTAMENTO', 'CASA', 'TERRENO', 'CUARTO'));
