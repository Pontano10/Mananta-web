-- Cobro por asistencia a actos (S49). Una cuota extraordinaria puede tomar sus hermanos de los presentes de una
-- convocatoria celebrada (alcance ASISTENTES), filtrados, si se quiere, por las categorías de
-- `cuota_extraordinaria_categoria` (ninguna = todas).

ALTER TABLE cuota_extraordinaria ADD COLUMN convocatoria_id UUID;
ALTER TABLE cuota_extraordinaria
    -- Sin cascada: una convocatoria con cobros no se borra (las celebradas ya no se pueden borrar).
    ADD CONSTRAINT fk_cuota_extra_convocatoria FOREIGN KEY (entidad_id, convocatoria_id)
        REFERENCES convocatoria (entidad_id, id);
ALTER TABLE cuota_extraordinaria DROP CONSTRAINT ck_cuota_extra_alcance;
ALTER TABLE cuota_extraordinaria
    ADD CONSTRAINT ck_cuota_extra_alcance CHECK (alcance IN ('TODOS', 'CATEGORIAS', 'HERMANOS', 'ASISTENTES')),
    ADD CONSTRAINT ck_cuota_extra_convocatoria CHECK ((alcance = 'ASISTENTES') = (convocatoria_id IS NOT NULL));

CREATE INDEX ix_cuota_extra_convocatoria ON cuota_extraordinaria (entidad_id, convocatoria_id)
    WHERE convocatoria_id IS NOT NULL;
