-- Ficheros y correo (S07, ARQUITECTURA §6, ADR-0005).

-- `fichero`: metadatos de cada fichero guardado en el almacenamiento S3. El contenido está en S3 con la
-- clave `entidades/{entidad_id}/{modulo}/{uuid}`: nunca lleva el nombre original.
CREATE TABLE fichero (
    id              UUID         NOT NULL,
    entidad_id      UUID         NOT NULL,
    modulo          VARCHAR(40)  NOT NULL,
    clave           VARCHAR(300) NOT NULL,
    nombre_original VARCHAR(255) NOT NULL,
    tipo_mime       VARCHAR(100) NOT NULL,
    tamano          BIGINT       NOT NULL,
    sha256          VARCHAR(64)  NOT NULL,
    subido_por      UUID,
    creado          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_fichero PRIMARY KEY (id),
    CONSTRAINT fk_fichero_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_fichero_subido_por FOREIGN KEY (subido_por) REFERENCES usuario (id),
    CONSTRAINT uq_fichero_clave UNIQUE (clave),
    CONSTRAINT ck_fichero_modulo CHECK (modulo ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT ck_fichero_tamano CHECK (tamano >= 0),
    CONSTRAINT ck_fichero_sha256 CHECK (sha256 ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_fichero_entidad_modulo ON fichero (entidad_id, modulo);

-- `correo_saliente`: outbox de correo. Se escribe en la misma transacción que la operación que lo
-- provoca y lo envía una tarea programada por lotes, con reintentos y espera exponencial.
CREATE TABLE correo_saliente (
    id               UUID         NOT NULL,
    entidad_id       UUID         NOT NULL,
    destinatario     VARCHAR(320) NOT NULL,
    remitente_nombre VARCHAR(250) NOT NULL,
    responder_a      VARCHAR(320),
    asunto           VARCHAR(255) NOT NULL,
    cuerpo_html      TEXT         NOT NULL,
    cuerpo_texto     TEXT         NOT NULL,
    adjuntos         UUID[]       NOT NULL DEFAULT '{}',
    estado           VARCHAR(20)  NOT NULL DEFAULT 'PENDIENTE',
    intentos         INTEGER      NOT NULL DEFAULT 0,
    proximo_intento  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    error            VARCHAR(500),
    id_mensaje       VARCHAR(255),
    enviado          TIMESTAMPTZ,
    creado           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_correo_saliente PRIMARY KEY (id),
    CONSTRAINT fk_correo_saliente_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_correo_saliente_estado CHECK (estado IN ('PENDIENTE', 'ENVIANDO', 'ENVIADO', 'FALLIDO')),
    CONSTRAINT ck_correo_saliente_intentos CHECK (intentos >= 0)
);

-- Cola de la tarea de envío: solo los pendientes, por orden de próximo intento.
CREATE INDEX ix_correo_saliente_pendiente ON correo_saliente (proximo_intento) WHERE estado = 'PENDIENTE';
-- Envíos interrumpidos (la instancia cayó a mitad de lote).
CREATE INDEX ix_correo_saliente_enviando ON correo_saliente (actualizado) WHERE estado = 'ENVIANDO';
-- Consulta por entidad y purga por antigüedad.
CREATE INDEX ix_correo_saliente_entidad ON correo_saliente (entidad_id, creado);
