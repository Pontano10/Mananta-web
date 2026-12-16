-- Biblioteca de documentos (S23, ESPECIFICACION §5 y §6).

-- `documento_carpeta`: carpetas anidadas hasta 3 niveles (lo comprueba el servicio; el CHECK, por si acaso).
-- El padre se referencia con clave compuesta para que sea siempre de la misma entidad.
CREATE TABLE documento_carpeta (
    id           UUID          NOT NULL,
    entidad_id   UUID          NOT NULL,
    padre_id     UUID,
    nombre       VARCHAR(100)  NOT NULL,
    nivel        SMALLINT      NOT NULL,
    creado       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version      BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_documento_carpeta PRIMARY KEY (id),
    CONSTRAINT uq_documento_carpeta_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_documento_carpeta_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    -- Una carpeta con subcarpetas no se puede borrar (409 carpeta_no_vacia en el servicio).
    CONSTRAINT fk_documento_carpeta_padre FOREIGN KEY (entidad_id, padre_id)
        REFERENCES documento_carpeta (entidad_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_documento_carpeta_nombre CHECK (length(btrim(nombre)) > 0),
    CONSTRAINT ck_documento_carpeta_nivel CHECK (nivel BETWEEN 1 AND 3),
    CONSTRAINT ck_documento_carpeta_padre CHECK (padre_id IS NULL OR padre_id <> id)
);

-- Nombre único entre carpetas hermanas, sin distinguir mayúsculas (la raíz cuenta como un padre más).
CREATE UNIQUE INDEX uq_documento_carpeta_nombre ON documento_carpeta
    (entidad_id, coalesce(padre_id, '00000000-0000-0000-0000-000000000000'::uuid), lower(nombre));

-- `documento`: la visibilidad es de cada documento. INTERNO = solo en Gestión; el resto sale en el portal.
-- `novedad_en` = última publicación o última versión subida mientras estaba publicado («Documentos recientes»).
CREATE TABLE documento (
    id               UUID           NOT NULL,
    entidad_id       UUID           NOT NULL,
    carpeta_id       UUID,
    titulo           VARCHAR(150)   NOT NULL,
    descripcion      VARCHAR(1000),
    visibilidad      VARCHAR(20)    NOT NULL DEFAULT 'INTERNO',
    publicado_en     TIMESTAMPTZ,
    novedad_en       TIMESTAMPTZ,
    creado_por       UUID           NOT NULL,
    actualizado_por  UUID           NOT NULL,
    creado           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    actualizado      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version          BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT pk_documento PRIMARY KEY (id),
    CONSTRAINT uq_documento_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_documento_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    -- Una carpeta con documentos no se puede borrar (409 carpeta_no_vacia en el servicio).
    CONSTRAINT fk_documento_carpeta FOREIGN KEY (entidad_id, carpeta_id)
        REFERENCES documento_carpeta (entidad_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_documento_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_documento_actualizado_por FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_documento_titulo CHECK (length(btrim(titulo)) > 0),
    CONSTRAINT ck_documento_visibilidad CHECK (visibilidad IN ('INTERNO', 'SOLO_CARGOS', 'TODOS', 'SELECCION')),
    CONSTRAINT ck_documento_publicado CHECK (visibilidad = 'INTERNO' OR publicado_en IS NOT NULL)
);

CREATE INDEX ix_documento_carpeta ON documento (entidad_id, carpeta_id);
CREATE INDEX ix_documento_visibilidad ON documento (entidad_id, visibilidad, novedad_en DESC);

-- `documento_version`: la vigente es la de número más alto. Como mucho 20 por documento (servicio).
CREATE TABLE documento_version (
    id            UUID          NOT NULL,
    entidad_id    UUID          NOT NULL,
    documento_id  UUID          NOT NULL,
    numero        INTEGER       NOT NULL,
    fichero_id    UUID          NOT NULL,
    nota          VARCHAR(200),
    subido_por    UUID          NOT NULL,
    subido        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_documento_version PRIMARY KEY (id),
    CONSTRAINT fk_documento_version_documento FOREIGN KEY (entidad_id, documento_id)
        REFERENCES documento (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_documento_version_fichero FOREIGN KEY (entidad_id, fichero_id) REFERENCES fichero (entidad_id, id),
    CONSTRAINT fk_documento_version_subido_por FOREIGN KEY (subido_por) REFERENCES usuario (id),
    CONSTRAINT uq_documento_version_numero UNIQUE (documento_id, numero),
    CONSTRAINT uq_documento_version_fichero UNIQUE (fichero_id),
    CONSTRAINT ck_documento_version_numero CHECK (numero > 0)
);

-- `documento_destinatario`: con visibilidad SELECCION, perfiles (se resuelven al consultar) y hermanos.
CREATE TABLE documento_destinatario (
    id            UUID  NOT NULL,
    entidad_id    UUID  NOT NULL,
    documento_id  UUID  NOT NULL,
    perfil_id     UUID,
    hermano_id    UUID,
    CONSTRAINT pk_documento_destinatario PRIMARY KEY (id),
    CONSTRAINT fk_documento_destinatario_documento FOREIGN KEY (entidad_id, documento_id)
        REFERENCES documento (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_documento_destinatario_perfil FOREIGN KEY (entidad_id, perfil_id)
        REFERENCES perfil (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_documento_destinatario_hermano FOREIGN KEY (entidad_id, hermano_id)
        REFERENCES hermano (entidad_id, id),
    CONSTRAINT ck_documento_destinatario_uno CHECK ((perfil_id IS NULL) <> (hermano_id IS NULL))
);

CREATE UNIQUE INDEX uq_documento_destinatario_perfil ON documento_destinatario (documento_id, perfil_id)
    WHERE perfil_id IS NOT NULL;
CREATE UNIQUE INDEX uq_documento_destinatario_hermano ON documento_destinatario (documento_id, hermano_id)
    WHERE hermano_id IS NOT NULL;
CREATE INDEX ix_documento_destinatario_perfil ON documento_destinatario (entidad_id, perfil_id)
    WHERE perfil_id IS NOT NULL;
CREATE INDEX ix_documento_destinatario_hermano ON documento_destinatario (entidad_id, hermano_id)
    WHERE hermano_id IS NOT NULL;
