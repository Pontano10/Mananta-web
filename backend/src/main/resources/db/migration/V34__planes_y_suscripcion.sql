-- Planes de Mananta y periodo de prueba (S38). Tablas de plataforma del módulo suscripcion: no son datos de
-- una sola entidad, salvo suscripcion_entidad, que solo lee el SuperAdmin o la propia entidad desde su sesión.

-- Catálogo de planes. El precio depende del número de hermanos activos (tramos).
CREATE TABLE plan (
    id          UUID         PRIMARY KEY,
    nombre      VARCHAR(80)  NOT NULL,
    descripcion VARCHAR(500),
    creado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_plan_nombre CHECK (length(btrim(nombre)) > 0)
);

CREATE UNIQUE INDEX uq_plan_nombre ON plan (lower(nombre));

-- Tramos de un plan, en orden: «hasta N hermanos activos → importe al mes». El último no tiene límite.
CREATE TABLE plan_tramo (
    plan_id        UUID          NOT NULL,
    orden          INTEGER       NOT NULL,
    hasta_hermanos INTEGER,
    importe        NUMERIC(12,2) NOT NULL,
    CONSTRAINT pk_plan_tramo PRIMARY KEY (plan_id, orden),
    CONSTRAINT fk_plan_tramo_plan FOREIGN KEY (plan_id) REFERENCES plan (id) ON DELETE CASCADE,
    CONSTRAINT ck_plan_tramo_orden CHECK (orden BETWEEN 1 AND 20),
    CONSTRAINT ck_plan_tramo_hasta CHECK (hasta_hermanos IS NULL OR hasta_hermanos > 0),
    CONSTRAINT ck_plan_tramo_importe CHECK (importe >= 0 AND importe <= 99999.99)
);

-- Configuración de la suscripción: una sola fila.
CREATE TABLE suscripcion_configuracion (
    id             SMALLINT    PRIMARY KEY DEFAULT 1,
    dias_prueba    INTEGER     NOT NULL DEFAULT 30,
    plan_defecto_id UUID,
    actualizado    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_suscripcion_configuracion_unica CHECK (id = 1),
    CONSTRAINT ck_suscripcion_configuracion_dias CHECK (dias_prueba BETWEEN 1 AND 365),
    CONSTRAINT fk_suscripcion_configuracion_plan FOREIGN KEY (plan_defecto_id) REFERENCES plan (id)
);

INSERT INTO suscripcion_configuracion (id, dias_prueba) VALUES (1, 30);

-- Plan de cada entidad y fecha desde la que está activa (fin de la prueba), que usará el cobro (S39).
CREATE TABLE suscripcion_entidad (
    entidad_id   UUID        PRIMARY KEY,
    plan_id      UUID,
    activa_desde DATE,
    actualizado  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_suscripcion_entidad_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_suscripcion_entidad_plan FOREIGN KEY (plan_id) REFERENCES plan (id)
);

CREATE INDEX ix_suscripcion_entidad_plan ON suscripcion_entidad (plan_id) WHERE plan_id IS NOT NULL;

-- Las entidades que ya existen: sin plan; las que no están en prueba, activas desde hoy.
INSERT INTO suscripcion_entidad (entidad_id, activa_desde)
SELECT id, CASE WHEN estado = 'PRUEBA' THEN NULL ELSE (now() AT TIME ZONE 'Europe/Madrid')::date END
  FROM entidad;

-- El paso automático de PRUEBA a ACTIVA busca las pruebas vencidas.
CREATE INDEX ix_entidad_fin_prueba ON entidad (fin_prueba) WHERE estado = 'PRUEBA';
