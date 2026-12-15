-- Solicitudes de cambio de datos que un hermano envía a Secretaría desde su portal (S20,
-- ESPECIFICACION §5). El hermano solo propone: Secretaría aplica o rechaza.
CREATE TABLE solicitud_cambio_datos (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    hermano_id      UUID          NOT NULL,
    solicitado_por  UUID          NOT NULL,
    -- Campos propuestos, separados por comas (email, telefono, direccion, codigoPostal, localidad,
    -- provincia). Un campo propuesto con valor nulo significa «quitar el dato».
    campos          VARCHAR(200)  NOT NULL DEFAULT '',
    email           VARCHAR(254),
    -- Teléfono y dirección cifrados como en la ficha (ADR-0006): `vN:<iv>:<cifrado>`.
    telefono        TEXT,
    direccion       TEXT,
    codigo_postal   TEXT,
    localidad       VARCHAR(100),
    provincia       VARCHAR(100),
    comentario      VARCHAR(1000),
    estado          VARCHAR(20)   NOT NULL DEFAULT 'PENDIENTE',
    motivo_rechazo  VARCHAR(500),
    resuelta_por    UUID,
    creada_en       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    resuelta_en     TIMESTAMPTZ,
    version         BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_solicitud_cambio_datos PRIMARY KEY (id),
    CONSTRAINT fk_solicitud_cambio_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    -- La ficha tiene que ser de la misma entidad (clave compuesta).
    CONSTRAINT fk_solicitud_cambio_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_solicitud_cambio_solicitado_por FOREIGN KEY (solicitado_por) REFERENCES usuario (id),
    CONSTRAINT fk_solicitud_cambio_resuelta_por FOREIGN KEY (resuelta_por) REFERENCES usuario (id),
    CONSTRAINT ck_solicitud_cambio_estado CHECK (estado IN ('PENDIENTE', 'APLICADA', 'RECHAZADA', 'ANULADA')),
    CONSTRAINT ck_solicitud_cambio_rechazo CHECK (estado <> 'RECHAZADA' OR motivo_rechazo IS NOT NULL),
    CONSTRAINT ck_solicitud_cambio_resuelta CHECK ((estado = 'PENDIENTE') = (resuelta_en IS NULL))
);

-- Como mucho una solicitud pendiente por hermano (también con dos envíos a la vez).
CREATE UNIQUE INDEX uq_solicitud_cambio_pendiente ON solicitud_cambio_datos (entidad_id, hermano_id)
    WHERE estado = 'PENDIENTE';
-- Lista de Gestión por estado y fecha.
CREATE INDEX ix_solicitud_cambio_estado ON solicitud_cambio_datos (entidad_id, estado, creada_en);
-- Última solicitud de un hermano (portal).
CREATE INDEX ix_solicitud_cambio_hermano ON solicitud_cambio_datos (entidad_id, hermano_id, creada_en);
