-- Envíos de actas y documentos con enlace seguro (S26, ESPECIFICACION §6).

-- `envio`: el id lo propone la SPA para que repetir la petición no duplique el envío.
CREATE TABLE envio (
    id            UUID           NOT NULL,
    entidad_id    UUID           NOT NULL,
    asunto        VARCHAR(150)   NOT NULL,
    mensaje       VARCHAR(2000),
    dias_validez  INTEGER        NOT NULL,
    caduca_el     DATE           NOT NULL,
    revocado_en   TIMESTAMPTZ,
    revocado_por  UUID,
    creado_por    UUID           NOT NULL,
    creado        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT pk_envio PRIMARY KEY (id),
    CONSTRAINT uq_envio_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_envio_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_envio_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_envio_revocado_por FOREIGN KEY (revocado_por) REFERENCES usuario (id),
    CONSTRAINT ck_envio_asunto CHECK (length(btrim(asunto)) > 0),
    CONSTRAINT ck_envio_dias CHECK (dias_validez BETWEEN 1 AND 90)
);

CREATE INDEX ix_envio_entidad_creado ON envio (entidad_id, creado DESC);

-- `envio_elemento`: un acta aprobada (se sirve su PDF vigente) o una versión concreta de un documento.
-- Si la versión se borra, el elemento queda sin ella («ya no está disponible»).
CREATE TABLE envio_elemento (
    id                   UUID          NOT NULL,
    entidad_id           UUID          NOT NULL,
    envio_id             UUID          NOT NULL,
    orden                INTEGER       NOT NULL,
    tipo                 VARCHAR(20)   NOT NULL,
    acta_id              UUID,
    documento_id         UUID,
    documento_version_id UUID,
    titulo               VARCHAR(250)  NOT NULL,
    CONSTRAINT pk_envio_elemento PRIMARY KEY (id),
    CONSTRAINT fk_envio_elemento_envio FOREIGN KEY (entidad_id, envio_id)
        REFERENCES envio (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_envio_elemento_acta FOREIGN KEY (entidad_id, acta_id) REFERENCES acta (entidad_id, id),
    CONSTRAINT fk_envio_elemento_version FOREIGN KEY (documento_version_id) REFERENCES documento_version (id)
        ON DELETE SET NULL,
    CONSTRAINT uq_envio_elemento_orden UNIQUE (envio_id, orden),
    CONSTRAINT ck_envio_elemento_orden CHECK (orden BETWEEN 1 AND 10),
    CONSTRAINT ck_envio_elemento_tipo CHECK (
        (tipo = 'ACTA' AND acta_id IS NOT NULL AND documento_id IS NULL AND documento_version_id IS NULL)
        OR (tipo = 'DOCUMENTO' AND acta_id IS NULL AND documento_id IS NOT NULL))
);

-- Una versión de documento solo puede estar en elementos de su misma entidad.
CREATE FUNCTION envio_elemento_misma_entidad() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.documento_version_id IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM documento_version v
             WHERE v.id = NEW.documento_version_id AND v.entidad_id = NEW.entidad_id
               AND v.documento_id = NEW.documento_id) THEN
        RAISE EXCEPTION 'La versión de documento no es de la entidad del envío' USING ERRCODE = '23503';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER envio_elemento_misma_entidad BEFORE INSERT ON envio_elemento
    FOR EACH ROW EXECUTE FUNCTION envio_elemento_misma_entidad();

-- `envio_destinatario`: un enlace por hermano. Del token solo se guarda su SHA-256. Al reenviar se crea
-- otra fila y la anterior queda revocada y apuntando a la nueva.
CREATE TABLE envio_destinatario (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    envio_id        UUID          NOT NULL,
    hermano_id      UUID          NOT NULL,
    numero          INTEGER       NOT NULL,
    nombre          VARCHAR(250)  NOT NULL,
    email_huella    VARCHAR(64)   NOT NULL,
    token_hash      BYTEA         NOT NULL,
    caduca_el       DATE          NOT NULL,
    correo_id       UUID,
    revocado_en     TIMESTAMPTZ,
    reemplazado_por UUID,
    primer_acceso   TIMESTAMPTZ,
    ultimo_acceso   TIMESTAMPTZ,
    consultas       INTEGER       NOT NULL DEFAULT 0,
    descargas       INTEGER       NOT NULL DEFAULT 0,
    creado          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_envio_destinatario PRIMARY KEY (id),
    CONSTRAINT uq_envio_destinatario_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_envio_destinatario_token UNIQUE (token_hash),
    CONSTRAINT fk_envio_destinatario_envio FOREIGN KEY (entidad_id, envio_id)
        REFERENCES envio (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_envio_destinatario_hermano FOREIGN KEY (entidad_id, hermano_id)
        REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_envio_destinatario_reemplazo FOREIGN KEY (entidad_id, reemplazado_por)
        REFERENCES envio_destinatario (entidad_id, id),
    CONSTRAINT ck_envio_destinatario_token CHECK (octet_length(token_hash) = 32),
    CONSTRAINT ck_envio_destinatario_reemplazo CHECK (reemplazado_por IS NULL OR revocado_en IS NOT NULL)
);

CREATE INDEX ix_envio_destinatario_envio ON envio_destinatario (envio_id, numero);

-- `envio_acceso`: cada vez que se abre la página del enlace o se descarga un elemento (sin IP: la IP
-- solo está en la auditoría).
CREATE TABLE envio_acceso (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    destinatario_id UUID          NOT NULL,
    instante        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    tipo            VARCHAR(20)   NOT NULL,
    elemento_orden  INTEGER,
    CONSTRAINT pk_envio_acceso PRIMARY KEY (id),
    CONSTRAINT fk_envio_acceso_destinatario FOREIGN KEY (entidad_id, destinatario_id)
        REFERENCES envio_destinatario (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_envio_acceso_tipo CHECK (
        (tipo = 'CONSULTA' AND elemento_orden IS NULL) OR (tipo = 'DESCARGA' AND elemento_orden IS NOT NULL))
);

CREATE INDEX ix_envio_acceso_destinatario ON envio_acceso (destinatario_id, instante DESC);

-- `limite_ventana` (comun): contadores por minuto para limitar peticiones sin estado en memoria. La clave
-- nunca lleva datos personales en claro (la IP va como HMAC). Una tarea purga las ventanas antiguas.
CREATE TABLE limite_ventana (
    clave    VARCHAR(120)  NOT NULL,
    ventana  TIMESTAMPTZ   NOT NULL,
    cuenta   INTEGER       NOT NULL,
    CONSTRAINT pk_limite_ventana PRIMARY KEY (clave, ventana)
);

CREATE INDEX ix_limite_ventana_ventana ON limite_ventana (ventana);
