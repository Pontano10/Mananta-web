-- Auditoría (S06, ARQUITECTURA §7): quién hizo qué, cuándo, en qué entidad y con qué resultado.
-- Tabla de plataforma: entidad_id es nulo en eventos sin entidad (p. ej. el login).
-- `detalle` nunca lleva valores de datos personales (lo comprueba comun.auditoria.Auditor).
CREATE TABLE auditoria (
    id          UUID         NOT NULL,
    instante    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    usuario_id  UUID,
    entidad_id  UUID,
    accion      VARCHAR(60)  NOT NULL,
    recurso     VARCHAR(60)  NOT NULL,
    recurso_id  VARCHAR(64),
    resultado   VARCHAR(20)  NOT NULL,
    ip          VARCHAR(45),
    peticion    VARCHAR(64),
    detalle     JSONB        NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT pk_auditoria PRIMARY KEY (id),
    CONSTRAINT ck_auditoria_resultado CHECK (resultado IN ('EXITO', 'DENEGADO', 'ERROR')),
    CONSTRAINT ck_auditoria_detalle CHECK (jsonb_typeof(detalle) = 'object')
);

-- Consultas previstas: actividad de una entidad por fechas, de una persona y purga por antigüedad.
CREATE INDEX ix_auditoria_entidad_instante ON auditoria (entidad_id, instante DESC);
CREATE INDEX ix_auditoria_usuario_instante ON auditoria (usuario_id, instante DESC);
CREATE INDEX ix_auditoria_instante ON auditoria (instante);

-- Solo inserción: ninguna conexión puede modificar ni borrar el rastro, tampoco la aplicación. La purga
-- por retención la hará una tarea de mantenimiento del propietario de la base, que desactiva el
-- disparador en su propia transacción (ARQUITECTURA §7).
CREATE FUNCTION auditoria_solo_insercion() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'La auditoría solo admite inserciones (% rechazado)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER tr_auditoria_sin_cambios
    BEFORE UPDATE OR DELETE ON auditoria
    FOR EACH ROW EXECUTE FUNCTION auditoria_solo_insercion();

CREATE TRIGGER tr_auditoria_sin_vaciado
    BEFORE TRUNCATE ON auditoria
    FOR EACH STATEMENT EXECUTE FUNCTION auditoria_solo_insercion();
