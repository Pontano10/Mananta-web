-- S36: espacios reservables y sus franjas. Las solicitudes y su aprobación llegan en S37.

-- Espacios de la entidad (el cuartel o la casa hermandad, o salas concretas).
CREATE TABLE espacio (
    id                   UUID          NOT NULL,
    entidad_id           UUID          NOT NULL,
    nombre               VARCHAR(100)  NOT NULL,
    descripcion          VARCHAR(500),
    aforo                INTEGER,
    normas               VARCHAR(4000),
    antelacion_min_dias  INTEGER       NOT NULL DEFAULT 2,
    antelacion_max_dias  INTEGER       NOT NULL DEFAULT 180,
    archivado            BOOLEAN       NOT NULL DEFAULT false,
    version              BIGINT        NOT NULL DEFAULT 0,
    creado               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_espacio PRIMARY KEY (id),
    CONSTRAINT uq_espacio_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_espacio_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_espacio_aforo CHECK (aforo IS NULL OR aforo BETWEEN 1 AND 10000),
    CONSTRAINT ck_espacio_antelacion CHECK (antelacion_min_dias BETWEEN 0 AND 90
        AND antelacion_max_dias BETWEEN 1 AND 730 AND antelacion_max_dias >= antelacion_min_dias)
);
CREATE UNIQUE INDEX uq_espacio_nombre ON espacio (entidad_id, lower(nombre));

-- Franjas de cada espacio: día completo, medio día (de una hora a otra) o por horas dentro de una ventana.
-- dias_semana es una máscara: lunes = 1, martes = 2, … domingo = 64.
CREATE TABLE franja_espacio (
    id                  UUID          NOT NULL,
    entidad_id          UUID          NOT NULL,
    espacio_id          UUID          NOT NULL,
    nombre              VARCHAR(60)   NOT NULL,
    tipo                VARCHAR(12)   NOT NULL,
    hora_inicio         TIME,
    hora_fin            TIME,
    duracion_min_horas  INTEGER,
    duracion_max_horas  INTEGER,
    dias_semana         INTEGER       NOT NULL DEFAULT 127,
    coste               NUMERIC(12,2),
    version             BIGINT        NOT NULL DEFAULT 0,
    creado              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_franja_espacio PRIMARY KEY (id),
    CONSTRAINT uq_franja_espacio_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_franja_espacio_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_franja_espacio_espacio FOREIGN KEY (entidad_id, espacio_id)
        REFERENCES espacio (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_franja_espacio_tipo CHECK (tipo IN ('DIA_COMPLETO', 'MEDIO_DIA', 'HORAS')),
    CONSTRAINT ck_franja_espacio_dias CHECK (dias_semana BETWEEN 1 AND 127),
    CONSTRAINT ck_franja_espacio_coste CHECK (coste IS NULL OR coste > 0),
    CONSTRAINT ck_franja_espacio_horas CHECK (
        (tipo = 'DIA_COMPLETO' AND hora_inicio IS NULL AND hora_fin IS NULL)
        OR (tipo <> 'DIA_COMPLETO' AND hora_inicio IS NOT NULL AND hora_fin IS NOT NULL AND hora_fin > hora_inicio)),
    CONSTRAINT ck_franja_espacio_duracion CHECK (
        (tipo = 'HORAS' AND duracion_min_horas BETWEEN 1 AND 24 AND duracion_max_horas BETWEEN duracion_min_horas AND 24)
        OR (tipo <> 'HORAS' AND duracion_min_horas IS NULL AND duracion_max_horas IS NULL))
);
CREATE UNIQUE INDEX uq_franja_espacio_nombre ON franja_espacio (espacio_id, lower(nombre));
CREATE INDEX ix_franja_espacio_espacio ON franja_espacio (entidad_id, espacio_id);
