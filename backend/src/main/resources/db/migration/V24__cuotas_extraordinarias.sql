-- Cuotas extraordinarias (S28, ESPECIFICACION §7). Un recibo por hermano y plazo, en la misma tabla y
-- con la misma numeración que los ordinarios.

CREATE TABLE cuota_extraordinaria (
    id           UUID          NOT NULL,
    entidad_id   UUID          NOT NULL,
    concepto     VARCHAR(150)  NOT NULL,
    descripcion  VARCHAR(1000),
    importe      NUMERIC(12,2) NOT NULL,
    fecha_cargo  DATE          NOT NULL,
    plazos       INTEGER       NOT NULL DEFAULT 1,
    alcance      VARCHAR(12)   NOT NULL,
    estado       VARCHAR(10)   NOT NULL DEFAULT 'BORRADOR',
    creado       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por   UUID          NOT NULL,
    emitida      TIMESTAMPTZ,
    emitida_por  UUID,
    version      BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_cuota_extraordinaria PRIMARY KEY (id),
    CONSTRAINT uq_cuota_extraordinaria_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_cuota_extra_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_cuota_extra_creado FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_cuota_extra_emitida FOREIGN KEY (emitida_por) REFERENCES usuario (id),
    CONSTRAINT ck_cuota_extra_importe CHECK (importe >= 0.01 AND importe <= 9999.99),
    CONSTRAINT ck_cuota_extra_plazos CHECK (plazos BETWEEN 1 AND 12),
    CONSTRAINT ck_cuota_extra_alcance CHECK (alcance IN ('TODOS', 'CATEGORIAS', 'HERMANOS')),
    CONSTRAINT ck_cuota_extra_estado CHECK (estado IN ('BORRADOR', 'EMITIDA'))
);

CREATE INDEX ix_cuota_extra_fecha ON cuota_extraordinaria (entidad_id, fecha_cargo DESC, id);

CREATE TABLE cuota_extraordinaria_categoria (
    entidad_id           UUID NOT NULL,
    cuota_extraordinaria_id UUID NOT NULL,
    categoria_cuota_id   UUID NOT NULL,
    CONSTRAINT pk_cuota_extra_categoria PRIMARY KEY (cuota_extraordinaria_id, categoria_cuota_id),
    CONSTRAINT fk_cuota_extra_cat_cuota FOREIGN KEY (entidad_id, cuota_extraordinaria_id)
        REFERENCES cuota_extraordinaria (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_cuota_extra_cat_categoria FOREIGN KEY (entidad_id, categoria_cuota_id)
        REFERENCES categoria_cuota (entidad_id, id)
);

-- Hermanos de la cuota: la selección elegida o, una vez emitida, quienes la tienen asignada.
CREATE TABLE cuota_extraordinaria_hermano (
    entidad_id           UUID NOT NULL,
    cuota_extraordinaria_id UUID NOT NULL,
    hermano_id           UUID NOT NULL,
    CONSTRAINT pk_cuota_extra_hermano PRIMARY KEY (cuota_extraordinaria_id, hermano_id),
    CONSTRAINT fk_cuota_extra_her_cuota FOREIGN KEY (entidad_id, cuota_extraordinaria_id)
        REFERENCES cuota_extraordinaria (entidad_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_cuota_extra_her_hermano FOREIGN KEY (entidad_id, hermano_id)
        REFERENCES hermano (entidad_id, id)
);

ALTER TABLE recibo ALTER COLUMN generacion_id DROP NOT NULL;
ALTER TABLE recibo ALTER COLUMN categoria_cuota_id DROP NOT NULL;
ALTER TABLE recibo ALTER COLUMN fraccionamiento DROP NOT NULL;
ALTER TABLE recibo ADD COLUMN cuota_extraordinaria_id UUID;
ALTER TABLE recibo ADD CONSTRAINT fk_recibo_cuota_extra FOREIGN KEY (entidad_id, cuota_extraordinaria_id)
    REFERENCES cuota_extraordinaria (entidad_id, id);

ALTER TABLE recibo DROP CONSTRAINT ck_recibo_tipo;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_tipo CHECK (tipo IN ('ORDINARIA', 'EXTRAORDINARIA'));
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_segun_tipo CHECK (
    (tipo = 'ORDINARIA' AND generacion_id IS NOT NULL AND categoria_cuota_id IS NOT NULL
        AND fraccionamiento IS NOT NULL AND cuota_extraordinaria_id IS NULL)
    OR (tipo = 'EXTRAORDINARIA' AND cuota_extraordinaria_id IS NOT NULL AND generacion_id IS NULL
        AND categoria_cuota_id IS NULL AND fraccionamiento IS NULL));

-- Idempotencia: un recibo por hermano y plazo de cada cuota extraordinaria.
CREATE UNIQUE INDEX uq_recibo_extraordinario ON recibo (entidad_id, cuota_extraordinaria_id, hermano_id, plazo)
    WHERE tipo = 'EXTRAORDINARIA';
CREATE INDEX ix_recibo_cuota_extra ON recibo (entidad_id, cuota_extraordinaria_id);
