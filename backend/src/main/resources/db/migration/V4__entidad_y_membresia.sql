-- Núcleo multientidad (S05, ADR-0003).
-- `entidad`: cada corporación bíblica o cofradía. Es una tabla de plataforma (no lleva entidad_id).
CREATE TABLE entidad (
    id          UUID         NOT NULL,
    tipo        VARCHAR(20)  NOT NULL,
    nombre      VARCHAR(200) NOT NULL,
    slug        VARCHAR(100) NOT NULL,
    estado      VARCHAR(20)  NOT NULL DEFAULT 'PRUEBA',
    creado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_entidad PRIMARY KEY (id),
    CONSTRAINT uq_entidad_slug UNIQUE (slug),
    CONSTRAINT ck_entidad_tipo CHECK (tipo IN ('CORPORACION', 'COFRADIA')),
    CONSTRAINT ck_entidad_estado CHECK (estado IN ('PRUEBA', 'ACTIVA', 'SOLO_LECTURA', 'SUSPENDIDA')),
    CONSTRAINT ck_entidad_slug CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$')
);

-- `membresia`: una persona (usuario) pertenece a una entidad. La ficha de hermano llega en E3
-- (hermano_id queda nulo hasta entonces, sin clave foránea todavía).
CREATE TABLE membresia (
    id          UUID         NOT NULL,
    entidad_id  UUID         NOT NULL,
    usuario_id  UUID         NOT NULL,
    hermano_id  UUID,
    estado      VARCHAR(20)  NOT NULL DEFAULT 'ACTIVA',
    desde       DATE         NOT NULL DEFAULT CURRENT_DATE,
    hasta       DATE,
    creado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_membresia PRIMARY KEY (id),
    CONSTRAINT fk_membresia_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_membresia_usuario FOREIGN KEY (usuario_id) REFERENCES usuario (id),
    CONSTRAINT ck_membresia_estado CHECK (estado IN ('ACTIVA', 'BAJA')),
    CONSTRAINT ck_membresia_fechas CHECK (hasta IS NULL OR hasta >= desde)
);

-- Como mucho una membresía activa por persona y entidad; las de baja quedan como historial.
CREATE UNIQUE INDEX uq_membresia_activa ON membresia (entidad_id, usuario_id) WHERE estado = 'ACTIVA';
-- Entidades de una persona (selector de entidad y comprobación en cada petición).
CREATE INDEX ix_membresia_usuario ON membresia (usuario_id, estado);
