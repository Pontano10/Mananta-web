-- Categorías de cuota, pagador y mandato SEPA (S17, ESPECIFICACION §7 y §8).

-- Categorías de cuota de cada entidad (Adulto, Menor, Jubilado…). Los importes llegan con S27.
CREATE TABLE categoria_cuota (
    id           UUID          NOT NULL,
    entidad_id   UUID          NOT NULL,
    nombre       VARCHAR(100)  NOT NULL,
    orden        SMALLINT      NOT NULL,
    activa       BOOLEAN       NOT NULL DEFAULT true,
    por_defecto  BOOLEAN       NOT NULL DEFAULT false,
    actualizado  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_categoria_cuota PRIMARY KEY (id),
    CONSTRAINT fk_categoria_cuota_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    -- Para que las claves foráneas desde otras tablas exijan la misma entidad.
    CONSTRAINT uq_categoria_cuota_entidad_id UNIQUE (entidad_id, id),
    -- La categoría por defecto se propone en las altas: no puede estar desactivada.
    CONSTRAINT ck_categoria_cuota_defecto_activa CHECK (NOT por_defecto OR activa)
);

CREATE UNIQUE INDEX uq_categoria_cuota_nombre ON categoria_cuota (entidad_id, lower(nombre));
-- Como mucho una por defecto en cada entidad.
CREATE UNIQUE INDEX uq_categoria_cuota_defecto ON categoria_cuota (entidad_id) WHERE por_defecto;

-- Categorías iniciales de las entidades que ya existen (las nuevas las crea la aplicación al darlas de alta).
INSERT INTO categoria_cuota (id, entidad_id, nombre, orden, por_defecto)
SELECT gen_random_uuid(), e.id, c.nombre, c.orden, c.orden = 0
  FROM entidad e
 CROSS JOIN (VALUES ('Adulto', 0), ('Menor', 1), ('Jubilado', 2)) AS c (nombre, orden);

-- Categoría de cada hermano: obligatoria; los existentes reciben la de por defecto.
ALTER TABLE hermano ADD COLUMN categoria_cuota_id UUID;
UPDATE hermano h SET categoria_cuota_id = c.id
  FROM categoria_cuota c WHERE c.entidad_id = h.entidad_id AND c.por_defecto;
ALTER TABLE hermano ALTER COLUMN categoria_cuota_id SET NOT NULL;
ALTER TABLE hermano ADD CONSTRAINT fk_hermano_categoria_cuota
    FOREIGN KEY (entidad_id, categoria_cuota_id) REFERENCES categoria_cuota (entidad_id, id);
CREATE INDEX ix_hermano_categoria_cuota ON hermano (entidad_id, categoria_cuota_id);

-- Pagador: otro hermano de la misma entidad que paga sus cuotas. Las reglas (activo, sin cadenas ni
-- ciclos) las comprueba la aplicación; aquí, que sea de la misma entidad y no él mismo.
ALTER TABLE hermano ADD COLUMN pagador_id UUID;
ALTER TABLE hermano ADD CONSTRAINT fk_hermano_pagador
    FOREIGN KEY (entidad_id, pagador_id) REFERENCES hermano (entidad_id, id);
ALTER TABLE hermano ADD CONSTRAINT ck_hermano_pagador CHECK (pagador_id IS NULL OR pagador_id <> id);
CREATE INDEX ix_hermano_pagador ON hermano (entidad_id, pagador_id) WHERE pagador_id IS NOT NULL;

-- Mandatos SEPA (esquema CORE, Rulebook del EPC 2025 v1.0) firmados por el titular de la cuenta.
CREATE TABLE mandato_sepa (
    id                  UUID          NOT NULL,
    entidad_id          UUID          NOT NULL,
    hermano_id          UUID          NOT NULL,
    -- Referencia única del mandato (UMR): única por acreedor, es decir, por entidad.
    referencia          VARCHAR(35)   NOT NULL,
    fecha_firma         DATE          NOT NULL,
    tipo                VARCHAR(10)   NOT NULL DEFAULT 'CORE',
    estado              VARCHAR(20)   NOT NULL DEFAULT 'VIGENTE',
    -- Huella HMAC del IBAN al registrar el mandato: si la cuenta cambia, hay que comunicarlo al banco.
    iban_huella_firma   VARCHAR(64)   NOT NULL,
    -- Último adeudo presentado (lo rellenarán las remesas, S30). Sin cobros en 36 meses, caduca.
    fecha_ultimo_cobro  DATE,
    fecha_cancelacion   DATE,
    motivo_cancelacion  VARCHAR(20),
    observacion         VARCHAR(500),
    creado              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por          UUID,
    actualizado         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version             BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_mandato_sepa PRIMARY KEY (id),
    CONSTRAINT fk_mandato_sepa_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_mandato_sepa_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT uq_mandato_sepa_referencia UNIQUE (entidad_id, referencia),
    CONSTRAINT ck_mandato_sepa_tipo CHECK (tipo IN ('CORE')),
    CONSTRAINT ck_mandato_sepa_estado CHECK (estado IN ('VIGENTE', 'CANCELADO', 'CADUCADO')),
    CONSTRAINT ck_mandato_sepa_referencia CHECK (referencia ~ '^[A-Z0-9/?:().,''+-]{1,35}$'),
    CONSTRAINT ck_mandato_sepa_cancelacion CHECK (
        (estado = 'VIGENTE' AND fecha_cancelacion IS NULL AND motivo_cancelacion IS NULL)
        OR (estado <> 'VIGENTE' AND fecha_cancelacion IS NOT NULL
            AND motivo_cancelacion IN ('PETICION_DEUDOR', 'CUENTA_RETIRADA', 'BAJA_HERMANO', 'CADUCIDAD', 'OTRO')))
);

CREATE INDEX ix_mandato_sepa_hermano ON mandato_sepa (entidad_id, hermano_id, fecha_firma);
-- Un solo mandato vigente por hermano.
CREATE UNIQUE INDEX uq_mandato_sepa_vigente ON mandato_sepa (hermano_id) WHERE estado = 'VIGENTE';
