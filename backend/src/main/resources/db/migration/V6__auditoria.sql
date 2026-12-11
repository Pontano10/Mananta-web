-- Auditoría (S06, ARQUITECTURA §7): quién hizo qué, cuándo, en qué entidad y con qué resultado.
-- Sin valores de datos personales: solo identificadores y datos técnicos. Tabla de plataforma
-- (entidad_id nulo en acciones sin entidad, como el login).
-- Sin claves foráneas: la auditoría sobrevive a la supresión de un usuario o una entidad (RGPD:
-- los identificadores dejan de poder asociarse a una persona).
CREATE TABLE auditoria (
    id         UUID         NOT NULL DEFAULT uuidv7(),
    instante   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    usuario_id UUID,
    entidad_id UUID,
    accion     VARCHAR(60)  NOT NULL,
    recurso    VARCHAR(60)  NOT NULL,
    recurso_id VARCHAR(100),
    resultado  VARCHAR(20)  NOT NULL,
    ip         VARCHAR(45),
    detalle    JSONB        NOT NULL DEFAULT '{}',
    CONSTRAINT pk_auditoria PRIMARY KEY (id),
    CONSTRAINT ck_auditoria_resultado CHECK (resultado IN ('EXITO', 'DENEGADO', 'ERROR')),
    CONSTRAINT ck_auditoria_accion CHECK (accion ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$'),
    CONSTRAINT ck_auditoria_detalle CHECK (jsonb_typeof(detalle) = 'object')
);

CREATE INDEX ix_auditoria_entidad_instante ON auditoria (entidad_id, instante DESC);
CREATE INDEX ix_auditoria_usuario_instante ON auditoria (usuario_id, instante DESC);
CREATE INDEX ix_auditoria_instante ON auditoria (instante DESC);
-- Localizar lo ocurrido en una petición a partir del X-Request-Id de un log.
CREATE INDEX ix_auditoria_peticion ON auditoria ((detalle ->> 'peticion'));

-- Solo inserción: nadie modifica ni borra el rastro, ni siquiera la aplicación por error. La purga por
-- retención, cuando se defina, la hará una migración o un rol de operación que desactive el disparador
-- de forma explícita y auditada.
CREATE FUNCTION auditoria_solo_insercion() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'La tabla auditoria solo admite inserciones (%)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER tr_auditoria_sin_modificar
    BEFORE UPDATE OR DELETE ON auditoria
    FOR EACH ROW EXECUTE FUNCTION auditoria_solo_insercion();

CREATE TRIGGER tr_auditoria_sin_vaciar
    BEFORE TRUNCATE ON auditoria
    FOR EACH STATEMENT EXECUTE FUNCTION auditoria_solo_insercion();
