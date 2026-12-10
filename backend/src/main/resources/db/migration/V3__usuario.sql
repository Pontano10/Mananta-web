-- Personas que han entrado en Mananta con su cuenta de auth-server (S04). Se vinculan por `sub`, el
-- identificador estable de auth-server; el correo y el nombre se actualizan en cada login.
-- No lleva entidad_id: una persona puede pertenecer a varias entidades (membresías en S05).
CREATE TABLE usuario (
    id             UUID         NOT NULL,
    sub            VARCHAR(255) NOT NULL,
    email          VARCHAR(320),
    nombre         VARCHAR(200),
    creado         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    ultimo_acceso  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    estado         VARCHAR(20)  NOT NULL DEFAULT 'ACTIVO',
    CONSTRAINT pk_usuario PRIMARY KEY (id),
    CONSTRAINT uq_usuario_sub UNIQUE (sub),
    CONSTRAINT ck_usuario_estado CHECK (estado IN ('ACTIVO', 'BLOQUEADO'))
);

-- Logout tokens de Back-Channel Logout ya usados (OIDC Back-Channel Logout §2.6): un `jti` repetido del
-- mismo emisor se rechaza. Se guardan hasta que el token caduca; después se borran.
CREATE TABLE logout_token_usado (
    emisor  VARCHAR(255) NOT NULL,
    jti     VARCHAR(255) NOT NULL,
    caduca  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_logout_token_usado PRIMARY KEY (emisor, jti)
);

CREATE INDEX ix_logout_token_usado_caduca ON logout_token_usado (caduca);
