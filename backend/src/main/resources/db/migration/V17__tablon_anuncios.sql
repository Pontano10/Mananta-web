-- Tablón de anuncios (S21, ESPECIFICACION §5 y §6).

-- Perfil y fichero se referencian con clave compuesta para que el destinatario o el adjunto sean
-- siempre de la misma entidad que el anuncio.
ALTER TABLE perfil ADD CONSTRAINT uq_perfil_entidad_id UNIQUE (entidad_id, id);
ALTER TABLE fichero ADD CONSTRAINT uq_fichero_entidad_id UNIQUE (entidad_id, id);

-- `anuncio`: el cuerpo es HTML ya saneado en el servidor con lista blanca. «Caducado» no es un estado:
-- se calcula con `caduca_el` (día en Europe/Madrid; visible hasta el final de ese día).
CREATE TABLE anuncio (
    id               UUID          NOT NULL,
    entidad_id       UUID          NOT NULL,
    titulo           VARCHAR(150)  NOT NULL,
    cuerpo_html      TEXT          NOT NULL,
    destino          VARCHAR(20)   NOT NULL,
    estado           VARCHAR(20)   NOT NULL DEFAULT 'BORRADOR',
    caduca_el        DATE,
    publicado_en     TIMESTAMPTZ,
    -- Cuándo se encoló el aviso por correo: se envía una sola vez por anuncio.
    aviso_enviado_en TIMESTAMPTZ,
    creado_por       UUID          NOT NULL,
    actualizado_por  UUID          NOT NULL,
    creado           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version          BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_anuncio PRIMARY KEY (id),
    CONSTRAINT uq_anuncio_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_anuncio_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_anuncio_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_anuncio_actualizado_por FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_anuncio_destino CHECK (destino IN ('TODOS', 'SELECCION')),
    CONSTRAINT ck_anuncio_estado CHECK (estado IN ('BORRADOR', 'PUBLICADO', 'RETIRADO')),
    CONSTRAINT ck_anuncio_titulo CHECK (length(btrim(titulo)) > 0),
    CONSTRAINT ck_anuncio_cuerpo CHECK (length(cuerpo_html) <= 20000),
    CONSTRAINT ck_anuncio_publicado CHECK (estado = 'BORRADOR' OR publicado_en IS NOT NULL)
);

-- Lista de Gestión y del portal: por estado y fecha de publicación.
CREATE INDEX ix_anuncio_entidad_estado ON anuncio (entidad_id, estado, publicado_en DESC);

-- `anuncio_destinatario`: con destino SELECCION, perfiles (se resuelven al consultar) y hermanos concretos.
CREATE TABLE anuncio_destinatario (
    id          UUID  NOT NULL,
    entidad_id  UUID  NOT NULL,
    anuncio_id  UUID  NOT NULL,
    perfil_id   UUID,
    hermano_id  UUID,
    CONSTRAINT pk_anuncio_destinatario PRIMARY KEY (id),
    CONSTRAINT fk_anuncio_destinatario_anuncio FOREIGN KEY (entidad_id, anuncio_id)
        REFERENCES anuncio (entidad_id, id) ON DELETE CASCADE,
    -- Si se borra un perfil personalizado, deja de ser destinatario.
    CONSTRAINT fk_anuncio_destinatario_perfil FOREIGN KEY (entidad_id, perfil_id)
        REFERENCES perfil (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_anuncio_destinatario_hermano FOREIGN KEY (entidad_id, hermano_id)
        REFERENCES hermano (entidad_id, id),
    CONSTRAINT ck_anuncio_destinatario_uno CHECK ((perfil_id IS NULL) <> (hermano_id IS NULL))
);

CREATE UNIQUE INDEX uq_anuncio_destinatario_perfil ON anuncio_destinatario (anuncio_id, perfil_id)
    WHERE perfil_id IS NOT NULL;
CREATE UNIQUE INDEX uq_anuncio_destinatario_hermano ON anuncio_destinatario (anuncio_id, hermano_id)
    WHERE hermano_id IS NOT NULL;
-- Visibilidad en el portal: «¿hay un destinatario con mi ficha o alguno de mis perfiles?».
CREATE INDEX ix_anuncio_destinatario_perfil ON anuncio_destinatario (entidad_id, perfil_id) WHERE perfil_id IS NOT NULL;
CREATE INDEX ix_anuncio_destinatario_hermano ON anuncio_destinatario (entidad_id, hermano_id) WHERE hermano_id IS NOT NULL;

-- `anuncio_adjunto`: hasta 5 ficheros por anuncio (lo limita el servicio).
CREATE TABLE anuncio_adjunto (
    id          UUID     NOT NULL,
    entidad_id  UUID     NOT NULL,
    anuncio_id  UUID     NOT NULL,
    fichero_id  UUID     NOT NULL,
    orden       INTEGER  NOT NULL,
    CONSTRAINT pk_anuncio_adjunto PRIMARY KEY (id),
    CONSTRAINT fk_anuncio_adjunto_anuncio FOREIGN KEY (entidad_id, anuncio_id)
        REFERENCES anuncio (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_anuncio_adjunto_fichero FOREIGN KEY (entidad_id, fichero_id) REFERENCES fichero (entidad_id, id),
    CONSTRAINT uq_anuncio_adjunto_fichero UNIQUE (fichero_id)
);

CREATE INDEX ix_anuncio_adjunto_anuncio ON anuncio_adjunto (anuncio_id, orden);
