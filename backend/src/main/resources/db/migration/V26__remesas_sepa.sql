-- Remesas SEPA (S30, ESPECIFICACION §7, ARQUITECTURA §9). Un adeudo por pagador y mandato; los recibos incluidos
-- pasan a REMESADO hasta que la remesa se marca como cargada (cobrados) o se anula (vuelven a pendientes).
-- El fichero y los IBAN guardados van cifrados en la aplicación (ADR-0006).

ALTER TABLE cuota_configuracion ADD COLUMN forma_envio_remesa VARCHAR(15) NOT NULL DEFAULT 'FICHERO_SEPA';
ALTER TABLE cuota_configuracion ADD CONSTRAINT ck_cuota_configuracion_envio
    CHECK (forma_envio_remesa IN ('FICHERO_SEPA', 'MANUAL'));

CREATE TABLE remesa_contador (
    entidad_id  UUID    NOT NULL,
    anio        INTEGER NOT NULL,
    ultimo      INTEGER NOT NULL,
    CONSTRAINT pk_remesa_contador PRIMARY KEY (entidad_id, anio)
);

CREATE TABLE remesa (
    id                UUID          NOT NULL,
    entidad_id        UUID          NOT NULL,
    anio              INTEGER       NOT NULL,
    numero            INTEGER       NOT NULL,
    referencia        VARCHAR(20)   NOT NULL,
    forma_envio       VARCHAR(15)   NOT NULL,
    fecha_cobro       DATE          NOT NULL,
    hasta             DATE          NOT NULL,
    estado            VARCHAR(10)   NOT NULL DEFAULT 'GENERADA',
    adeudos           INTEGER       NOT NULL,
    recibos           INTEGER       NOT NULL,
    total             NUMERIC(12,2) NOT NULL,
    msg_id            VARCHAR(35)   NOT NULL,
    acreedor_nombre   VARCHAR(70)   NOT NULL,
    xml_cifrado       TEXT,
    xml_huella        VARCHAR(64),
    creado            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por        UUID          NOT NULL,
    cargada           TIMESTAMPTZ,
    cargada_por       UUID,
    anulada           TIMESTAMPTZ,
    anulada_por       UUID,
    motivo_anulacion  VARCHAR(300),
    version           BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_remesa PRIMARY KEY (id),
    CONSTRAINT uq_remesa_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_remesa_numero UNIQUE (entidad_id, anio, numero),
    CONSTRAINT uq_remesa_msg_id UNIQUE (entidad_id, msg_id),
    CONSTRAINT fk_remesa_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_remesa_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_remesa_cargada_por FOREIGN KEY (cargada_por) REFERENCES usuario (id),
    CONSTRAINT fk_remesa_anulada_por FOREIGN KEY (anulada_por) REFERENCES usuario (id),
    CONSTRAINT ck_remesa_forma CHECK (forma_envio IN ('FICHERO_SEPA', 'MANUAL')),
    CONSTRAINT ck_remesa_estado CHECK (estado IN ('GENERADA', 'CARGADA', 'ANULADA')),
    CONSTRAINT ck_remesa_cifras CHECK (adeudos > 0 AND recibos >= adeudos AND total > 0),
    CONSTRAINT ck_remesa_xml CHECK ((forma_envio = 'FICHERO_SEPA') = (xml_cifrado IS NOT NULL AND xml_huella IS NOT NULL)),
    CONSTRAINT ck_remesa_anulacion CHECK ((estado = 'ANULADA') = (anulada IS NOT NULL AND motivo_anulacion IS NOT NULL)),
    CONSTRAINT ck_remesa_cargada CHECK ((estado = 'CARGADA') = (cargada IS NOT NULL))
);

CREATE INDEX ix_remesa_entidad ON remesa (entidad_id, creado DESC);

-- Un adeudo por pagador: copia de lo que se envió al banco (titular, IBAN cifrado, mandato), para volver a
-- descargar la relación igual aunque la ficha cambie después.
CREATE TABLE remesa_adeudo (
    id                   UUID          NOT NULL,
    entidad_id           UUID          NOT NULL,
    remesa_id            UUID          NOT NULL,
    orden                INTEGER       NOT NULL,
    pagador_id           UUID          NOT NULL,
    mandato_id           UUID          NOT NULL,
    mandato_referencia   VARCHAR(35)   NOT NULL,
    mandato_fecha_firma  DATE          NOT NULL,
    secuencia            VARCHAR(4)    NOT NULL,
    titular              VARCHAR(70)   NOT NULL,
    iban_cifrado         TEXT          NOT NULL,
    iban_final           VARCHAR(4)    NOT NULL,
    end_to_end_id        VARCHAR(35)   NOT NULL,
    concepto             VARCHAR(140)  NOT NULL,
    importe              NUMERIC(12,2) NOT NULL,
    CONSTRAINT pk_remesa_adeudo PRIMARY KEY (id),
    CONSTRAINT uq_remesa_adeudo_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_remesa_adeudo_pagador UNIQUE (remesa_id, pagador_id),
    CONSTRAINT uq_remesa_adeudo_e2e UNIQUE (remesa_id, end_to_end_id),
    CONSTRAINT fk_remesa_adeudo_remesa FOREIGN KEY (entidad_id, remesa_id) REFERENCES remesa (entidad_id, id),
    CONSTRAINT ck_remesa_adeudo_secuencia CHECK (secuencia IN ('FRST', 'RCUR')),
    CONSTRAINT ck_remesa_adeudo_importe CHECK (importe > 0)
);

CREATE INDEX ix_remesa_adeudo_mandato ON remesa_adeudo (entidad_id, mandato_id);

-- Qué recibos fueron en cada adeudo (se conserva aunque la remesa se anule).
CREATE TABLE remesa_recibo (
    entidad_id  UUID          NOT NULL,
    remesa_id   UUID          NOT NULL,
    adeudo_id   UUID          NOT NULL,
    recibo_id   UUID          NOT NULL,
    importe     NUMERIC(12,2) NOT NULL,
    CONSTRAINT pk_remesa_recibo PRIMARY KEY (remesa_id, recibo_id),
    CONSTRAINT fk_remesa_recibo_remesa FOREIGN KEY (entidad_id, remesa_id) REFERENCES remesa (entidad_id, id),
    CONSTRAINT fk_remesa_recibo_adeudo FOREIGN KEY (entidad_id, adeudo_id) REFERENCES remesa_adeudo (entidad_id, id),
    CONSTRAINT fk_remesa_recibo_recibo FOREIGN KEY (entidad_id, recibo_id) REFERENCES recibo (entidad_id, id)
);

CREATE INDEX ix_remesa_recibo_recibo ON remesa_recibo (entidad_id, recibo_id);

-- Recibos: la remesa en la que están ahora y el estado REMESADO (sin cobros mientras tanto).
ALTER TABLE recibo ADD COLUMN remesa_id UUID;
ALTER TABLE recibo ADD CONSTRAINT fk_recibo_remesa FOREIGN KEY (entidad_id, remesa_id) REFERENCES remesa (entidad_id, id);
CREATE INDEX ix_recibo_remesa ON recibo (entidad_id, remesa_id) WHERE remesa_id IS NOT NULL;

ALTER TABLE recibo DROP CONSTRAINT ck_recibo_estado;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado
    CHECK (estado IN ('PENDIENTE', 'PARCIAL', 'COBRADO', 'ANULADO', 'REMESADO'));
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_estado_cobrado;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado_cobrado CHECK (
    (estado = 'PENDIENTE' AND importe_cobrado = 0)
    OR (estado = 'PARCIAL' AND importe_cobrado > 0 AND importe_cobrado < importe)
    OR (estado = 'COBRADO' AND importe_cobrado = importe)
    OR (estado = 'REMESADO' AND importe_cobrado = 0 AND remesa_id IS NOT NULL)
    OR estado = 'ANULADO');

-- Cobros: el que nace al marcar una remesa como cargada.
ALTER TABLE cobro DROP CONSTRAINT ck_cobro_medio;
ALTER TABLE cobro ADD CONSTRAINT ck_cobro_medio CHECK (medio IN ('EFECTIVO', 'TRANSFERENCIA', 'DOMICILIACION'));
ALTER TABLE cobro ADD COLUMN remesa_id UUID;
ALTER TABLE cobro ADD CONSTRAINT fk_cobro_remesa FOREIGN KEY (entidad_id, remesa_id) REFERENCES remesa (entidad_id, id);
ALTER TABLE cobro ADD CONSTRAINT ck_cobro_remesa CHECK ((medio = 'DOMICILIACION') = (remesa_id IS NOT NULL));
