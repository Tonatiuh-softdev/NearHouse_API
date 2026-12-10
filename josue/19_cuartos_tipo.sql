-- Josué: permite guardar cuartos en la tabla propiedad.
-- Ejecutar en la base de datos de Railway (después de 17_borrado_logico_anuncios.sql).
-- Solo cambia la restricción de tipo; no toca datos existentes.
-- Es seguro ejecutarlo más de una vez.

ALTER TABLE public.propiedad DROP CONSTRAINT IF EXISTS ck_propiedad_tipo;

ALTER TABLE public.propiedad ADD CONSTRAINT ck_propiedad_tipo
    CHECK (t_tipo_propiedad IN ('DEPARTAMENTO', 'CASA', 'TERRENO', 'CUARTO'));
