-- Ficha de hermano (S15, ESPECIFICACION §8). Primer módulo con datos de negocio: lleva entidad_id y
-- pasa por el filtro común. DNI, IBAN, teléfono y dirección se guardan cifrados (ADR-0006) como
-- `vN:<iv>:<cifrado>`; el DNI tiene además su huella HMAC para buscar y evitar duplicados.
CREATE TABLE hermano (
    id                UUID         NOT NULL,
    entidad_id        UUID         NOT NULL,
    -- Número de hermano: único en la entidad también con hermanos de baja (no se reutiliza).
    numero            INTEGER      NOT NULL,
    nombre            VARCHAR(100) NOT NULL,
    apellido1         VARCHAR(100) NOT NULL,
    apellido2         VARCHAR(100),
    -- Nombre y apellidos sin tildes y en minúsculas, para buscar (lo calcula la aplicación).
    nombre_busqueda   VARCHAR(310) NOT NULL,
    dni               TEXT,
    dni_huella        VARCHAR(64),
    fecha_nacimiento  DATE,
    sexo              VARCHAR(20),
    fecha_alta        DATE         NOT NULL,
    estado            VARCHAR(20)  NOT NULL DEFAULT 'ACTIVO',
    email             VARCHAR(254),
    telefono          TEXT,
    direccion         TEXT,
    codigo_postal     TEXT,
    localidad         VARCHAR(100),
    provincia         VARCHAR(100),
    iban              TEXT,
    observaciones     VARCHAR(2000),
    creado            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    creado_por        UUID,
    actualizado       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado_por   UUID,
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_hermano PRIMARY KEY (id),
    CONSTRAINT fk_hermano_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_hermano_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_hermano_actualizado_por FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT uq_hermano_numero UNIQUE (entidad_id, numero),
    -- Para que las claves foráneas desde otras tablas exijan la misma entidad.
    CONSTRAINT uq_hermano_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT ck_hermano_numero CHECK (numero > 0),
    CONSTRAINT ck_hermano_estado CHECK (estado IN ('ACTIVO', 'BAJA')),
    CONSTRAINT ck_hermano_sexo CHECK (sexo IS NULL OR sexo IN ('MUJER', 'HOMBRE', 'OTRO'))
);

-- Un mismo DNI no puede estar en dos fichas de la misma entidad (en otra entidad sí).
CREATE UNIQUE INDEX uq_hermano_dni ON hermano (entidad_id, dni_huella) WHERE dni_huella IS NOT NULL;
-- Búsqueda por nombre dentro de la entidad.
CREATE INDEX ix_hermano_nombre ON hermano (entidad_id, nombre_busqueda);

-- Vínculo de un acceso con su ficha: la ficha tiene que ser de la misma entidad (clave compuesta).
ALTER TABLE membresia
    ADD CONSTRAINT fk_membresia_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id);
ALTER TABLE acceso_pendiente
    ADD CONSTRAINT fk_acceso_pendiente_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id);

-- Una ficha tiene como mucho un acceso vigente en su entidad.
CREATE UNIQUE INDEX uq_membresia_hermano ON membresia (entidad_id, hermano_id)
    WHERE hermano_id IS NOT NULL AND estado IN ('ACTIVA', 'BLOQUEADA');
