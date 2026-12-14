-- Alta y gestión de entidades por el SuperAdmin (S08).

-- Datos de la entidad. El IBAN va cifrado en la aplicación (ADR-0006): aquí solo hay texto cifrado.
-- El resto son datos de una persona jurídica, no de un particular, y se guardan en claro.
ALTER TABLE entidad
    ADD COLUMN cif                  VARCHAR(9),
    ADD COLUMN direccion            VARCHAR(200),
    ADD COLUMN localidad            VARCHAR(100),
    ADD COLUMN provincia            VARCHAR(100),
    ADD COLUMN codigo_postal        VARCHAR(5),
    ADD COLUMN telefono             VARCHAR(20),
    ADD COLUMN email_contacto       VARCHAR(254),
    ADD COLUMN logo_fichero_id      UUID,
    ADD COLUMN color_primario       VARCHAR(7),
    ADD COLUMN color_secundario     VARCHAR(7),
    ADD COLUMN iban_cifrado         VARCHAR(500),
    ADD COLUMN acreedor_sepa_id     VARCHAR(35),
    ADD COLUMN inicio_ejercicio_mes SMALLINT NOT NULL DEFAULT 1,
    ADD COLUMN inicio_ejercicio_dia SMALLINT NOT NULL DEFAULT 1,
    ADD COLUMN fin_prueba           DATE,
    ADD COLUMN motivo_estado        VARCHAR(500),
    ADD CONSTRAINT fk_entidad_logo FOREIGN KEY (logo_fichero_id) REFERENCES fichero (id),
    ADD CONSTRAINT ck_entidad_codigo_postal CHECK (codigo_postal IS NULL OR codigo_postal ~ '^[0-9]{5}$'),
    ADD CONSTRAINT ck_entidad_color_primario CHECK (color_primario IS NULL OR color_primario ~ '^#[0-9A-F]{6}$'),
    ADD CONSTRAINT ck_entidad_color_secundario CHECK (color_secundario IS NULL OR color_secundario ~ '^#[0-9A-F]{6}$'),
    ADD CONSTRAINT ck_entidad_inicio_ejercicio CHECK (
        inicio_ejercicio_mes BETWEEN 1 AND 12 AND inicio_ejercicio_dia BETWEEN 1 AND 31);

-- Un CIF solo puede pertenecer a una entidad.
CREATE UNIQUE INDEX uq_entidad_cif ON entidad (cif) WHERE cif IS NOT NULL;
-- Búsqueda del listado de plataforma por nombre.
CREATE INDEX ix_entidad_nombre ON entidad (lower(nombre));

-- Perfiles de cada entidad (ADR-0004). S08 crea los perfiles base y los cargos predefinidos del tipo;
-- la matriz de permisos (permiso_perfil) y la asignación a membresías llegan en S12.
CREATE TABLE perfil (
    id          UUID         NOT NULL,
    entidad_id  UUID         NOT NULL,
    codigo      VARCHAR(40)  NOT NULL,
    nombre      VARCHAR(100) NOT NULL,
    tipo        VARCHAR(20)  NOT NULL,
    editable    BOOLEAN      NOT NULL,
    orden       SMALLINT     NOT NULL DEFAULT 0,
    creado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_perfil PRIMARY KEY (id),
    CONSTRAINT fk_perfil_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT uq_perfil_codigo UNIQUE (entidad_id, codigo),
    CONSTRAINT ck_perfil_tipo CHECK (tipo IN ('BASE', 'CARGO', 'PERSONALIZADO')),
    CONSTRAINT ck_perfil_codigo CHECK (codigo ~ '^[A-Z][A-Z0-9_]*$')
);
