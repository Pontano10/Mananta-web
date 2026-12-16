-- Convocatorias de juntas y asambleas (S24, ESPECIFICACION §6).

-- `evento`: origen del evento. Los que crea una convocatoria solo se cambian desde ella. El calendario no
-- conoce la tabla de convocatorias: solo guarda el origen y su id.
ALTER TABLE evento ADD COLUMN origen VARCHAR(20) NOT NULL DEFAULT 'MANUAL';
ALTER TABLE evento ADD COLUMN origen_id UUID;
ALTER TABLE evento ADD CONSTRAINT ck_evento_origen CHECK (origen IN ('MANUAL', 'CONVOCATORIA'));
ALTER TABLE evento ADD CONSTRAINT ck_evento_origen_id CHECK ((origen = 'MANUAL') = (origen_id IS NULL));

-- `convocatoria`: primera y segunda convocatoria en UTC (la segunda, el mismo día en Madrid). Quórum en
-- porcentaje de convocados; en primera, nulo = mitad más uno.
CREATE TABLE convocatoria (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    tipo_acto_id    UUID          NOT NULL,
    titulo          VARCHAR(150)  NOT NULL,
    primera         TIMESTAMPTZ   NOT NULL,
    segunda         TIMESTAMPTZ,
    lugar           VARCHAR(200),
    observaciones   VARCHAR(2000),
    destino         VARCHAR(20)   NOT NULL,
    estado          VARCHAR(20)   NOT NULL DEFAULT 'BORRADOR',
    quorum_primera  INTEGER,
    quorum_segunda  INTEGER       NOT NULL DEFAULT 0,
    evento_id       UUID,
    avisos_cambio   INTEGER       NOT NULL DEFAULT 0,
    convocada_en    TIMESTAMPTZ,
    celebrada_en    TIMESTAMPTZ,
    cancelada_en    TIMESTAMPTZ,
    creado_por      UUID          NOT NULL,
    actualizado_por UUID          NOT NULL,
    creado          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version         BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_convocatoria PRIMARY KEY (id),
    CONSTRAINT uq_convocatoria_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_convocatoria_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    -- Un acto con convocatorias no se puede borrar (409 en_uso en el servicio; RESTRICT por si acaso).
    CONSTRAINT fk_convocatoria_tipo_acto FOREIGN KEY (entidad_id, tipo_acto_id)
        REFERENCES tipo_acto (entidad_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_convocatoria_evento FOREIGN KEY (entidad_id, evento_id) REFERENCES evento (entidad_id, id),
    CONSTRAINT fk_convocatoria_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_convocatoria_actualizado_por FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_convocatoria_destino CHECK (destino IN ('TODOS', 'SELECCION')),
    CONSTRAINT ck_convocatoria_estado CHECK (estado IN ('BORRADOR', 'CONVOCADA', 'CELEBRADA', 'CANCELADA')),
    CONSTRAINT ck_convocatoria_titulo CHECK (length(btrim(titulo)) > 0),
    CONSTRAINT ck_convocatoria_segunda CHECK (segunda IS NULL OR segunda > primera),
    CONSTRAINT ck_convocatoria_quorum CHECK ((quorum_primera IS NULL OR quorum_primera BETWEEN 0 AND 100)
        AND quorum_segunda BETWEEN 0 AND 100),
    CONSTRAINT ck_convocatoria_convocada CHECK (estado = 'BORRADOR' OR estado = 'CANCELADA' OR convocada_en IS NOT NULL)
);

CREATE INDEX ix_convocatoria_entidad_estado ON convocatoria (entidad_id, estado, primera DESC);
CREATE INDEX ix_convocatoria_tipo_acto ON convocatoria (entidad_id, tipo_acto_id);

-- `convocatoria_punto`: orden del día.
CREATE TABLE convocatoria_punto (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    convocatoria_id UUID          NOT NULL,
    orden           INTEGER       NOT NULL,
    texto           VARCHAR(500)  NOT NULL,
    CONSTRAINT pk_convocatoria_punto PRIMARY KEY (id),
    CONSTRAINT fk_convocatoria_punto_convocatoria FOREIGN KEY (entidad_id, convocatoria_id)
        REFERENCES convocatoria (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_convocatoria_punto_orden UNIQUE (convocatoria_id, orden),
    CONSTRAINT ck_convocatoria_punto_texto CHECK (length(btrim(texto)) > 0)
);

-- `convocatoria_destinatario`: con destino SELECCION, perfiles y hermanos elegidos (se resuelven al convocar).
CREATE TABLE convocatoria_destinatario (
    id              UUID  NOT NULL,
    entidad_id      UUID  NOT NULL,
    convocatoria_id UUID  NOT NULL,
    perfil_id       UUID,
    hermano_id      UUID,
    CONSTRAINT pk_convocatoria_destinatario PRIMARY KEY (id),
    CONSTRAINT fk_convocatoria_destinatario_convocatoria FOREIGN KEY (entidad_id, convocatoria_id)
        REFERENCES convocatoria (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_convocatoria_destinatario_perfil FOREIGN KEY (entidad_id, perfil_id)
        REFERENCES perfil (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_convocatoria_destinatario_hermano FOREIGN KEY (entidad_id, hermano_id)
        REFERENCES hermano (entidad_id, id),
    CONSTRAINT ck_convocatoria_destinatario_uno CHECK ((perfil_id IS NULL) <> (hermano_id IS NULL))
);

CREATE UNIQUE INDEX uq_convocatoria_destinatario_perfil ON convocatoria_destinatario (convocatoria_id, perfil_id)
    WHERE perfil_id IS NOT NULL;
CREATE UNIQUE INDEX uq_convocatoria_destinatario_hermano ON convocatoria_destinatario (convocatoria_id, hermano_id)
    WHERE hermano_id IS NOT NULL;

-- `convocatoria_convocado`: foto de los convocados al convocar (para la asistencia y el quórum). Una
-- persona es su ficha, su acceso o ambos; el nombre se copia para que la lista no cambie después.
CREATE TABLE convocatoria_convocado (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    convocatoria_id UUID          NOT NULL,
    hermano_id      UUID,
    usuario_id      UUID,
    numero          INTEGER,
    nombre          VARCHAR(250)  NOT NULL,
    confirmacion    VARCHAR(10),
    asistencia      VARCHAR(20)   NOT NULL DEFAULT 'AUSENTE',
    creado          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_convocatoria_convocado PRIMARY KEY (id),
    CONSTRAINT uq_convocatoria_convocado_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_convocatoria_convocado_convocatoria FOREIGN KEY (entidad_id, convocatoria_id)
        REFERENCES convocatoria (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_convocatoria_convocado_hermano FOREIGN KEY (entidad_id, hermano_id)
        REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_convocatoria_convocado_usuario FOREIGN KEY (usuario_id) REFERENCES usuario (id),
    CONSTRAINT ck_convocatoria_convocado_persona CHECK (hermano_id IS NOT NULL OR usuario_id IS NOT NULL),
    CONSTRAINT ck_convocatoria_convocado_confirmacion CHECK (confirmacion IS NULL OR confirmacion IN ('SI', 'NO')),
    CONSTRAINT ck_convocatoria_convocado_asistencia CHECK (asistencia IN ('PRESENTE', 'AUSENTE', 'EXCUSADO'))
);

CREATE UNIQUE INDEX uq_convocatoria_convocado_hermano ON convocatoria_convocado (convocatoria_id, hermano_id)
    WHERE hermano_id IS NOT NULL;
CREATE UNIQUE INDEX uq_convocatoria_convocado_usuario ON convocatoria_convocado (convocatoria_id, usuario_id)
    WHERE usuario_id IS NOT NULL;
-- Portal: «mis convocatorias» por ficha o por acceso.
CREATE INDEX ix_convocatoria_convocado_hermano ON convocatoria_convocado (entidad_id, hermano_id) WHERE hermano_id IS NOT NULL;
CREATE INDEX ix_convocatoria_convocado_usuario ON convocatoria_convocado (entidad_id, usuario_id) WHERE usuario_id IS NOT NULL;

-- `convocatoria_envio`: un correo por dirección y tipo de aviso. Se guarda la huella SHA-256 de la
-- dirección normalizada, no la dirección. La restricción única impide duplicados aunque dos reenvíos
-- lleguen a la vez.
CREATE TABLE convocatoria_envio (
    id                 UUID         NOT NULL,
    entidad_id         UUID         NOT NULL,
    convocatoria_id    UUID         NOT NULL,
    convocado_id       UUID         NOT NULL,
    email_huella       VARCHAR(64)  NOT NULL,
    tipo               VARCHAR(30)  NOT NULL,
    correo_saliente_id UUID,
    creado             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_convocatoria_envio PRIMARY KEY (id),
    CONSTRAINT fk_convocatoria_envio_convocatoria FOREIGN KEY (entidad_id, convocatoria_id)
        REFERENCES convocatoria (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_convocatoria_envio_convocado FOREIGN KEY (entidad_id, convocado_id)
        REFERENCES convocatoria_convocado (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_convocatoria_envio UNIQUE (convocatoria_id, email_huella, tipo),
    CONSTRAINT ck_convocatoria_envio_huella CHECK (email_huella ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_convocatoria_envio_tipo CHECK (tipo ~ '^(CONVOCATORIA|CANCELACION|CAMBIO_[0-9]+)$')
);

CREATE INDEX ix_convocatoria_envio_convocado ON convocatoria_envio (convocado_id);
