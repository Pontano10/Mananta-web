-- Cobros manuales y estados de los recibos (S29, ESPECIFICACION §7). Los cobros no se borran: se anulan con
-- motivo. El estado del recibo lo calcula el servicio a partir de los cobros vigentes.

ALTER TABLE recibo DROP CONSTRAINT ck_recibo_estado;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado CHECK (estado IN ('PENDIENTE', 'PARCIAL', 'COBRADO', 'ANULADO'));

ALTER TABLE recibo ADD COLUMN importe_cobrado NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE recibo ADD COLUMN anulado TIMESTAMPTZ;
ALTER TABLE recibo ADD COLUMN anulado_por UUID;
ALTER TABLE recibo ADD COLUMN motivo_anulacion VARCHAR(300);
ALTER TABLE recibo ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE recibo ADD CONSTRAINT fk_recibo_anulado_por FOREIGN KEY (anulado_por) REFERENCES usuario (id);
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_cobrado CHECK (importe_cobrado >= 0 AND importe_cobrado <= importe);
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_anulacion CHECK (
    (estado = 'ANULADO' AND anulado IS NOT NULL AND motivo_anulacion IS NOT NULL AND importe_cobrado = 0)
    OR (estado <> 'ANULADO' AND anulado IS NULL AND motivo_anulacion IS NULL));
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado_cobrado CHECK (
    (estado = 'PENDIENTE' AND importe_cobrado = 0)
    OR (estado = 'PARCIAL' AND importe_cobrado > 0 AND importe_cobrado < importe)
    OR (estado = 'COBRADO' AND importe_cobrado = importe)
    OR estado = 'ANULADO');

CREATE INDEX ix_recibo_estado_pagador ON recibo (entidad_id, estado, pagador_id);

CREATE TABLE cobro (
    id                UUID          NOT NULL,
    entidad_id        UUID          NOT NULL,
    recibo_id         UUID          NOT NULL,
    fecha             DATE          NOT NULL,
    importe           NUMERIC(12,2) NOT NULL,
    medio             VARCHAR(15)   NOT NULL,
    nota              VARCHAR(200),
    lote_id           UUID,
    creado            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por        UUID          NOT NULL,
    anulado           TIMESTAMPTZ,
    anulado_por       UUID,
    motivo_anulacion  VARCHAR(300),
    CONSTRAINT pk_cobro PRIMARY KEY (id),
    CONSTRAINT uq_cobro_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_cobro_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_cobro_recibo FOREIGN KEY (entidad_id, recibo_id) REFERENCES recibo (entidad_id, id),
    CONSTRAINT fk_cobro_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_cobro_anulado_por FOREIGN KEY (anulado_por) REFERENCES usuario (id),
    CONSTRAINT ck_cobro_importe CHECK (importe > 0),
    CONSTRAINT ck_cobro_medio CHECK (medio IN ('EFECTIVO', 'TRANSFERENCIA')),
    CONSTRAINT ck_cobro_anulacion CHECK ((anulado IS NULL AND motivo_anulacion IS NULL AND anulado_por IS NULL)
        OR (anulado IS NOT NULL AND motivo_anulacion IS NOT NULL))
);

CREATE INDEX ix_cobro_recibo ON cobro (entidad_id, recibo_id);
CREATE INDEX ix_cobro_fecha ON cobro (entidad_id, fecha);
