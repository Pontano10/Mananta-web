-- Calendario de eventos (S22, ESPECIFICACION §5 y §6).

-- El tipo de acto se referencia con clave compuesta para que sea siempre de la misma entidad que el evento.
ALTER TABLE tipo_acto ADD CONSTRAINT uq_tipo_acto_entidad_id UNIQUE (entidad_id, id);

-- `evento`: inicio y fin en UTC. Un evento «todo el día» va de las 00:00 (Madrid) de su primer día a
-- las 00:00 del día siguiente al último. Sin hora de fin, `fin` = `inicio`.
CREATE TABLE evento (
    id               UUID          NOT NULL,
    entidad_id       UUID          NOT NULL,
    titulo           VARCHAR(150)  NOT NULL,
    tipo_acto_id     UUID,
    inicio           TIMESTAMPTZ   NOT NULL,
    fin              TIMESTAMPTZ   NOT NULL,
    todo_el_dia      BOOLEAN       NOT NULL DEFAULT false,
    lugar            VARCHAR(200),
    descripcion      VARCHAR(2000),
    visibilidad      VARCHAR(20)   NOT NULL DEFAULT 'TODOS',
    cancelado        BOOLEAN       NOT NULL DEFAULT false,
    creado_por       UUID          NOT NULL,
    actualizado_por  UUID          NOT NULL,
    creado           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version          BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_evento PRIMARY KEY (id),
    CONSTRAINT uq_evento_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_evento_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    -- Un acto con eventos no se puede borrar (409 en_uso en el servicio; RESTRICT por si acaso).
    CONSTRAINT fk_evento_tipo_acto FOREIGN KEY (entidad_id, tipo_acto_id)
        REFERENCES tipo_acto (entidad_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_evento_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_evento_actualizado_por FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_evento_visibilidad CHECK (visibilidad IN ('TODOS', 'SOLO_CARGOS')),
    CONSTRAINT ck_evento_titulo CHECK (length(btrim(titulo)) > 0),
    CONSTRAINT ck_evento_fechas CHECK (fin >= inicio AND (NOT todo_el_dia OR fin > inicio))
);

-- Consulta por rango (solapamiento) y «próximos eventos».
CREATE INDEX ix_evento_entidad_inicio ON evento (entidad_id, inicio);
CREATE INDEX ix_evento_entidad_fin ON evento (entidad_id, fin);
-- «¿Está en uso este acto?».
CREATE INDEX ix_evento_tipo_acto ON evento (entidad_id, tipo_acto_id) WHERE tipo_acto_id IS NOT NULL;
