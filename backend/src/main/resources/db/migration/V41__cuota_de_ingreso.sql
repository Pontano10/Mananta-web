-- Cuota de ingreso y plazos largos (S50). La cuota de ingreso es una cuota extraordinaria de un solo hermano; los
-- plazos de cualquier extraordinaria pueden ser mensuales, trimestrales, semestrales o anuales, hasta la duración
-- máxima que fije cada entidad (12 meses de inicio, 60 como mucho).

ALTER TABLE cuota_configuracion
    ADD COLUMN duracion_maxima_meses INTEGER       NOT NULL DEFAULT 12,
    ADD COLUMN ingreso_activa        BOOLEAN       NOT NULL DEFAULT false,
    ADD COLUMN ingreso_concepto      VARCHAR(150)  NOT NULL DEFAULT 'Cuota de ingreso',
    ADD COLUMN ingreso_importe       NUMERIC(12,2),
    ADD COLUMN ingreso_frecuencia    VARCHAR(12)   NOT NULL DEFAULT 'MENSUAL',
    ADD COLUMN ingreso_plazos        INTEGER       NOT NULL DEFAULT 1;
ALTER TABLE cuota_configuracion
    ADD CONSTRAINT ck_cuota_configuracion_duracion CHECK (duracion_maxima_meses BETWEEN 12 AND 60),
    ADD CONSTRAINT ck_cuota_configuracion_ingreso_importe CHECK (
        (ingreso_importe IS NULL AND NOT ingreso_activa) OR (ingreso_importe >= 0.01 AND ingreso_importe <= 9999.99)),
    ADD CONSTRAINT ck_cuota_configuracion_ingreso_frec CHECK (
        ingreso_frecuencia IN ('ANUAL', 'SEMESTRAL', 'TRIMESTRAL', 'MENSUAL')),
    ADD CONSTRAINT ck_cuota_configuracion_ingreso_plazos CHECK (ingreso_plazos BETWEEN 1 AND 60);

ALTER TABLE cuota_extraordinaria
    ADD COLUMN frecuencia VARCHAR(12) NOT NULL DEFAULT 'MENSUAL',
    ADD COLUMN ingreso    BOOLEAN     NOT NULL DEFAULT false,
    -- NULL: domiciliada si quien paga tiene mandato vigente al emitir (S28).
    ADD COLUMN forma_pago VARCHAR(15);
ALTER TABLE cuota_extraordinaria DROP CONSTRAINT ck_cuota_extra_plazos;
ALTER TABLE cuota_extraordinaria
    ADD CONSTRAINT ck_cuota_extra_frecuencia CHECK (frecuencia IN ('ANUAL', 'SEMESTRAL', 'TRIMESTRAL', 'MENSUAL')),
    ADD CONSTRAINT ck_cuota_extra_plazos CHECK (plazos = 1 OR (plazos > 1 AND plazos * CASE frecuencia
        WHEN 'ANUAL' THEN 12 WHEN 'SEMESTRAL' THEN 6 WHEN 'TRIMESTRAL' THEN 3 ELSE 1 END <= 60)),
    ADD CONSTRAINT ck_cuota_extra_ingreso CHECK (NOT ingreso OR alcance = 'HERMANOS'),
    ADD CONSTRAINT ck_cuota_extra_forma CHECK (forma_pago IN ('DOMICILIACION', 'VENTANILLA'));

CREATE INDEX ix_cuota_extra_ingreso ON cuota_extraordinaria (entidad_id, ingreso, fecha_cargo DESC, id);
CREATE INDEX ix_cuota_extra_hermano ON cuota_extraordinaria_hermano (entidad_id, hermano_id);
