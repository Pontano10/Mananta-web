-- S40 · Impago y suspensión de las entidades (módulo suscripcion, tablas de plataforma).

-- Periodo de gracia antes de pasar a solo lectura y cada cuántos días se repite el aviso (0 = sin recordatorios).
ALTER TABLE suscripcion_configuracion
    ADD COLUMN impago_dias_gracia INTEGER NOT NULL DEFAULT 30,
    ADD COLUMN impago_dias_aviso  INTEGER NOT NULL DEFAULT 7,
    ADD CONSTRAINT ck_suscripcion_configuracion_gracia CHECK (impago_dias_gracia BETWEEN 1 AND 180),
    ADD CONSTRAINT ck_suscripcion_configuracion_aviso CHECK (impago_dias_aviso BETWEEN 0 AND 30);

-- Fecha de la última devolución de la cuota: marca la deuda hasta que se cobre o se anule.
ALTER TABLE suscripcion_cuota ADD COLUMN devuelta_el DATE;

UPDATE suscripcion_cuota c
   SET devuelta_el = COALESCE((SELECT a.devuelto_fecha FROM suscripcion_adeudo a WHERE a.id = c.adeudo_id),
                              (c.actualizado AT TIME ZONE 'Europe/Madrid')::date)
 WHERE c.estado = 'DEVUELTA';

CREATE INDEX ix_suscripcion_cuota_deuda ON suscripcion_cuota (entidad_id)
    WHERE devuelta_el IS NOT NULL AND estado IN ('DEVUELTA', 'PENDIENTE', 'REMESADA');

-- Un impago por entidad abierto como mucho; los resueltos quedan como historial.
CREATE TABLE suscripcion_impago (
    id                 UUID         PRIMARY KEY,
    entidad_id         UUID         NOT NULL,
    inicio             DATE         NOT NULL,
    estado             VARCHAR(10)  NOT NULL DEFAULT 'ABIERTO',
    avisos             INTEGER      NOT NULL DEFAULT 0,
    ultimo_aviso       DATE,
    solo_lectura       TIMESTAMPTZ,
    bloqueo_automatico BOOLEAN      NOT NULL DEFAULT FALSE,
    suspendida         TIMESTAMPTZ,
    suspendida_por     UUID,
    suspension_motivo  VARCHAR(300),
    resuelto           TIMESTAMPTZ,
    reactivada         BOOLEAN      NOT NULL DEFAULT FALSE,
    creado             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_suscripcion_impago_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_suscripcion_impago_estado CHECK (estado IN ('ABIERTO', 'RESUELTO')),
    CONSTRAINT ck_suscripcion_impago_resuelto CHECK ((estado = 'RESUELTO') = (resuelto IS NOT NULL))
);

CREATE UNIQUE INDEX uq_suscripcion_impago_abierto ON suscripcion_impago (entidad_id) WHERE estado = 'ABIERTO';
CREATE INDEX ix_suscripcion_impago_entidad ON suscripcion_impago (entidad_id, creado DESC);
