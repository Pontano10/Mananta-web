-- Cobro mensual de Mananta a las entidades por remesa SEPA (S39). Tablas de plataforma del módulo suscripcion:
-- las gestiona el SuperAdmin; cada entidad solo lee lo suyo desde su sesión. Los IBAN van cifrados (ADR-0006).

-- Datos de Mananta como acreedor SEPA, en la fila única de la configuración de la suscripción.
ALTER TABLE suscripcion_configuracion
    ADD COLUMN acreedor_nombre       VARCHAR(70),
    ADD COLUMN acreedor_iban_cifrado TEXT,
    ADD COLUMN acreedor_iban_final   VARCHAR(4),
    ADD COLUMN acreedor_id           VARCHAR(35);

-- Mandato SEPA (CORE) que firma cada entidad para que Mananta le cobre. Uno vigente por entidad.
CREATE TABLE suscripcion_mandato (
    id                 UUID         PRIMARY KEY,
    entidad_id         UUID         NOT NULL,
    referencia         VARCHAR(35)  NOT NULL,
    titular            VARCHAR(70)  NOT NULL,
    iban_cifrado       TEXT         NOT NULL,
    iban_final         VARCHAR(4)   NOT NULL,
    fecha_firma        DATE         NOT NULL,
    estado             VARCHAR(10)  NOT NULL DEFAULT 'VIGENTE',
    fecha_ultimo_cobro DATE,
    motivo_cancelacion VARCHAR(300),
    creado             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    creado_por         UUID,
    cancelado          TIMESTAMPTZ,
    CONSTRAINT fk_suscripcion_mandato_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_suscripcion_mandato_estado CHECK (estado IN ('VIGENTE', 'CANCELADO'))
);

CREATE UNIQUE INDEX uq_suscripcion_mandato_referencia ON suscripcion_mandato (referencia);
CREATE UNIQUE INDEX uq_suscripcion_mandato_vigente ON suscripcion_mandato (entidad_id) WHERE estado = 'VIGENTE';
CREATE INDEX ix_suscripcion_mandato_entidad ON suscripcion_mandato (entidad_id, creado DESC);

-- Remesa mensual de Mananta: un fichero pain.008 con un cargo por entidad.
CREATE TABLE suscripcion_remesa (
    id               UUID          PRIMARY KEY,
    anio             INTEGER       NOT NULL,
    numero           INTEGER       NOT NULL,
    referencia       VARCHAR(20)   NOT NULL,
    mes              DATE          NOT NULL,
    fecha_cobro      DATE          NOT NULL,
    estado           VARCHAR(10)   NOT NULL DEFAULT 'GENERADA',
    adeudos          INTEGER       NOT NULL,
    cuotas           INTEGER       NOT NULL,
    total            NUMERIC(12,2) NOT NULL,
    msg_id           VARCHAR(35)   NOT NULL,
    xml_cifrado      TEXT          NOT NULL,
    xml_huella       VARCHAR(64)   NOT NULL,
    devueltos        INTEGER       NOT NULL DEFAULT 0,
    importe_devuelto NUMERIC(12,2) NOT NULL DEFAULT 0,
    creado           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por       UUID,
    descargada       TIMESTAMPTZ,
    cargada          TIMESTAMPTZ,
    cargada_por      UUID,
    anulada          TIMESTAMPTZ,
    anulada_por      UUID,
    motivo_anulacion VARCHAR(300),
    CONSTRAINT uq_suscripcion_remesa_numero UNIQUE (anio, numero),
    CONSTRAINT uq_suscripcion_remesa_msg UNIQUE (msg_id),
    CONSTRAINT ck_suscripcion_remesa_estado CHECK (estado IN ('GENERADA', 'CARGADA', 'ANULADA')),
    CONSTRAINT ck_suscripcion_remesa_mes CHECK (extract(day FROM mes) = 1),
    CONSTRAINT ck_suscripcion_remesa_total CHECK (total > 0)
);

CREATE INDEX ix_suscripcion_remesa_creado ON suscripcion_remesa (creado DESC);

-- Cargo de una entidad en una remesa (la suma de sus cuotas).
CREATE TABLE suscripcion_adeudo (
    id                 UUID          PRIMARY KEY,
    remesa_id          UUID          NOT NULL,
    orden              INTEGER       NOT NULL,
    entidad_id         UUID          NOT NULL,
    mandato_id         UUID          NOT NULL,
    mandato_referencia VARCHAR(35)   NOT NULL,
    mandato_fecha_firma DATE         NOT NULL,
    secuencia          VARCHAR(4)    NOT NULL,
    titular            VARCHAR(70)   NOT NULL,
    iban_final         VARCHAR(4)    NOT NULL,
    end_to_end_id      VARCHAR(35)   NOT NULL,
    concepto           VARCHAR(140)  NOT NULL,
    importe            NUMERIC(12,2) NOT NULL,
    devuelto_fecha     DATE,
    devuelto_motivo    VARCHAR(4),
    CONSTRAINT fk_suscripcion_adeudo_remesa FOREIGN KEY (remesa_id) REFERENCES suscripcion_remesa (id),
    CONSTRAINT fk_suscripcion_adeudo_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_suscripcion_adeudo_mandato FOREIGN KEY (mandato_id) REFERENCES suscripcion_mandato (id),
    CONSTRAINT uq_suscripcion_adeudo_entidad UNIQUE (remesa_id, entidad_id),
    CONSTRAINT ck_suscripcion_adeudo_secuencia CHECK (secuencia IN ('FRST', 'RCUR')),
    CONSTRAINT ck_suscripcion_adeudo_importe CHECK (importe > 0)
);

CREATE INDEX ix_suscripcion_adeudo_mandato ON suscripcion_adeudo (mandato_id);

-- Cuota mensual de una entidad: una por entidad y mes, con el importe congelado al generarla.
CREATE TABLE suscripcion_cuota (
    id          UUID          PRIMARY KEY,
    entidad_id  UUID          NOT NULL,
    mes         DATE          NOT NULL,
    importe     NUMERIC(12,2) NOT NULL,
    plan_nombre VARCHAR(80)   NOT NULL,
    tramo       INTEGER       NOT NULL,
    hermanos    INTEGER       NOT NULL,
    estado      VARCHAR(10)   NOT NULL DEFAULT 'PENDIENTE',
    remesa_id   UUID,
    adeudo_id   UUID,
    medio_cobro VARCHAR(15),
    fecha_cobro DATE,
    motivo      VARCHAR(300),
    creado      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT fk_suscripcion_cuota_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_suscripcion_cuota_remesa FOREIGN KEY (remesa_id) REFERENCES suscripcion_remesa (id),
    CONSTRAINT fk_suscripcion_cuota_adeudo FOREIGN KEY (adeudo_id) REFERENCES suscripcion_adeudo (id),
    CONSTRAINT uq_suscripcion_cuota_mes UNIQUE (entidad_id, mes),
    CONSTRAINT ck_suscripcion_cuota_mes CHECK (extract(day FROM mes) = 1),
    CONSTRAINT ck_suscripcion_cuota_importe CHECK (importe > 0),
    CONSTRAINT ck_suscripcion_cuota_estado
        CHECK (estado IN ('PENDIENTE', 'REMESADA', 'COBRADA', 'DEVUELTA', 'ANULADA')),
    CONSTRAINT ck_suscripcion_cuota_medio CHECK (medio_cobro IS NULL OR medio_cobro IN ('DOMICILIACION', 'TRANSFERENCIA')),
    CONSTRAINT ck_suscripcion_cuota_remesada CHECK (estado <> 'REMESADA' OR remesa_id IS NOT NULL)
);

CREATE INDEX ix_suscripcion_cuota_estado ON suscripcion_cuota (estado, mes) WHERE estado IN ('PENDIENTE', 'DEVUELTA');
CREATE INDEX ix_suscripcion_cuota_remesa ON suscripcion_cuota (remesa_id) WHERE remesa_id IS NOT NULL;

-- Correlativo de las remesas de Mananta por año.
CREATE TABLE suscripcion_remesa_contador (
    anio   INTEGER PRIMARY KEY,
    ultimo INTEGER NOT NULL
);
