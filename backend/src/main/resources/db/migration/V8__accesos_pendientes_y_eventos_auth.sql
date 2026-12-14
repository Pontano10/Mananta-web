-- Alta del Administrador e invitaciones (S09).

-- Perfiles de cada membresía (ADR-0004). S09 asigna los del acceso pendiente al vincular; la gestión
-- por pantalla llega en S13. Lleva entidad_id para pasar por el filtro común como cualquier dato de
-- negocio.
CREATE TABLE membresia_perfil (
    membresia_id UUID        NOT NULL,
    perfil_id    UUID        NOT NULL,
    entidad_id   UUID        NOT NULL,
    creado       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_membresia_perfil PRIMARY KEY (membresia_id, perfil_id),
    CONSTRAINT fk_membresia_perfil_membresia FOREIGN KEY (membresia_id) REFERENCES membresia (id),
    CONSTRAINT fk_membresia_perfil_perfil FOREIGN KEY (perfil_id) REFERENCES perfil (id),
    CONSTRAINT fk_membresia_perfil_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id)
);

CREATE INDEX ix_membresia_perfil_entidad ON membresia_perfil (entidad_id);

-- `acceso_pendiente`: invitación de una persona a una entidad, con los perfiles que tendrá al entrar.
-- Hace además de outbox de las llamadas a auth-server: `operacion` es lo que falta por hacer allí
-- (INVITAR o ANULAR) y la tarea de envío la reintenta con espera ante 429, 5xx o fallos de red.
CREATE TABLE acceso_pendiente (
    id              UUID         NOT NULL,
    entidad_id      UUID         NOT NULL,
    -- Correo normalizado (sin espacios y en minúsculas): la vinculación compara con él.
    email           VARCHAR(320) NOT NULL,
    nombre          VARCHAR(200),
    -- Ficha de hermano (E3); nulo para un Administrador sin ficha.
    hermano_id      UUID,
    perfiles        VARCHAR(40)[] NOT NULL,
    estado          VARCHAR(20)  NOT NULL DEFAULT 'PENDIENTE',
    -- Identificador de la invitación en auth-server (lo devuelve su 201).
    invitacion_id   VARCHAR(100),
    operacion       VARCHAR(20),
    intentos        INTEGER      NOT NULL DEFAULT 0,
    proximo_intento TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- Código estable de auth-server del último fallo (p. ej. too_many_requests); nunca texto libre.
    error           VARCHAR(60),
    usuario_id      UUID,
    creado_por      UUID         NOT NULL,
    creado          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    enviado         TIMESTAMPTZ,
    caduca          TIMESTAMPTZ  NOT NULL,
    aceptado        TIMESTAMPTZ,
    CONSTRAINT pk_acceso_pendiente PRIMARY KEY (id),
    CONSTRAINT fk_acceso_pendiente_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_acceso_pendiente_usuario FOREIGN KEY (usuario_id) REFERENCES usuario (id),
    CONSTRAINT fk_acceso_pendiente_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT ck_acceso_pendiente_estado CHECK (estado IN ('PENDIENTE', 'ACEPTADO', 'ANULADO', 'CADUCADO')),
    CONSTRAINT ck_acceso_pendiente_operacion CHECK (operacion IS NULL OR operacion IN ('INVITAR', 'ANULAR')),
    CONSTRAINT ck_acceso_pendiente_email CHECK (email = lower(btrim(email)) AND email LIKE '%_@_%'),
    CONSTRAINT ck_acceso_pendiente_perfiles CHECK (cardinality(perfiles) > 0),
    CONSTRAINT ck_acceso_pendiente_intentos CHECK (intentos >= 0)
);

-- Una sola invitación pendiente por correo y entidad (reenviar anula la anterior y crea otra).
CREATE UNIQUE INDEX uq_acceso_pendiente_email ON acceso_pendiente (entidad_id, email) WHERE estado = 'PENDIENTE';
-- Vinculación en el login: accesos pendientes de un correo en cualquier entidad.
CREATE INDEX ix_acceso_pendiente_vincular ON acceso_pendiente (email) WHERE estado = 'PENDIENTE';
-- Cola de la tarea de envío.
CREATE INDEX ix_acceso_pendiente_operacion ON acceso_pendiente (proximo_intento) WHERE operacion IS NOT NULL;
-- Listado por entidad y límite de frecuencia por persona.
CREATE INDEX ix_acceso_pendiente_entidad ON acceso_pendiente (entidad_id, creado DESC);
CREATE INDEX ix_acceso_pendiente_creado_por ON acceso_pendiente (creado_por, creado);

-- Bloqueos que vienen de auth-server (webhook de eventos de usuario). Cada motivo se guarda aparte
-- para que un desbloqueo levante solo el suyo: `estado` es BLOQUEADO mientras quede alguno.
ALTER TABLE usuario
    ADD COLUMN bloqueo_auth_cuenta BOOLEAN     NOT NULL DEFAULT false,
    ADD COLUMN bloqueo_auth_app    BOOLEAN     NOT NULL DEFAULT false,
    ADD COLUMN borrado_auth        TIMESTAMPTZ;

-- Eventos del webhook ya procesados (se repiten: entrega «al menos una vez»). Sin datos personales.
CREATE TABLE evento_auth (
    id        VARCHAR(100) NOT NULL,
    tipo      VARCHAR(60)  NOT NULL,
    time_ms   BIGINT       NOT NULL,
    aplicado  BOOLEAN      NOT NULL,
    recibido  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evento_auth PRIMARY KEY (id)
);

CREATE INDEX ix_evento_auth_recibido ON evento_auth (recibido);

-- Último instante aplicado por persona y tipo de cambio: un evento más antiguo que llega tarde no
-- deshace uno más reciente (la entrega puede llegar desordenada).
CREATE TABLE evento_auth_ultimo (
    sub     VARCHAR(255) NOT NULL,
    clave   VARCHAR(40)  NOT NULL,
    time_ms BIGINT       NOT NULL,
    CONSTRAINT pk_evento_auth_ultimo PRIMARY KEY (sub, clave)
);
