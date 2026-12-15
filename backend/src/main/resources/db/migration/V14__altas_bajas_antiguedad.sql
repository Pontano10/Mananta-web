-- Altas, bajas y antigüedad de los hermanos (S16, ESPECIFICACION §8).

-- Periodos de pertenencia: cada alta abre uno, cada baja lo cierra y cada reingreso abre otro.
CREATE TABLE hermano_periodo (
    id                UUID          NOT NULL,
    entidad_id        UUID          NOT NULL,
    hermano_id        UUID          NOT NULL,
    fecha_alta        DATE          NOT NULL,
    fecha_baja        DATE,
    motivo_baja       VARCHAR(20),
    observacion_baja  VARCHAR(500),
    creado            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version           BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_hermano_periodo PRIMARY KEY (id),
    -- La ficha tiene que ser de la misma entidad.
    CONSTRAINT fk_hermano_periodo_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT ck_hermano_periodo_fechas CHECK (fecha_baja IS NULL OR fecha_baja >= fecha_alta),
    CONSTRAINT ck_hermano_periodo_motivo CHECK (
        (fecha_baja IS NULL AND motivo_baja IS NULL AND observacion_baja IS NULL)
        OR (fecha_baja IS NOT NULL AND motivo_baja IN ('VOLUNTARIA', 'IMPAGO', 'FALLECIMIENTO', 'EXPULSION', 'OTRO')))
);

CREATE INDEX ix_hermano_periodo_hermano ON hermano_periodo (entidad_id, hermano_id, fecha_alta);
-- Como mucho un periodo abierto por hermano.
CREATE UNIQUE INDEX uq_hermano_periodo_abierto ON hermano_periodo (hermano_id) WHERE fecha_baja IS NULL;

-- Fecha desde la que cuenta la antigüedad según la regla de la entidad (la mantiene la aplicación) y
-- fecha de la última baja (vacía si está activo). Con ellas se ordena sin calcular en cada consulta.
ALTER TABLE hermano
    ADD COLUMN fecha_antiguedad DATE,
    ADD COLUMN fecha_baja DATE;
UPDATE hermano SET fecha_antiguedad = fecha_alta;
ALTER TABLE hermano ALTER COLUMN fecha_antiguedad SET NOT NULL;
CREATE INDEX ix_hermano_antiguedad ON hermano (entidad_id, estado, fecha_antiguedad, numero);

-- Cada hermano existente recibe su periodo. En S15 no había bajas: si alguno lo estuviera, se cierra hoy.
INSERT INTO hermano_periodo (id, entidad_id, hermano_id, fecha_alta, fecha_baja, motivo_baja)
SELECT gen_random_uuid(), entidad_id, id, fecha_alta,
       CASE WHEN estado = 'BAJA' THEN GREATEST(fecha_alta, CURRENT_DATE) END,
       CASE WHEN estado = 'BAJA' THEN 'OTRO' END
  FROM hermano;
UPDATE hermano h SET fecha_baja = p.fecha_baja
  FROM hermano_periodo p WHERE p.hermano_id = h.id AND h.estado = 'BAJA';

-- Regla de antigüedad de la entidad (decisión por defecto: solo cuenta el periodo actual).
ALTER TABLE entidad
    ADD COLUMN regla_antiguedad VARCHAR(20) NOT NULL DEFAULT 'PERIODO_ACTUAL',
    ADD CONSTRAINT ck_entidad_regla_antiguedad CHECK (regla_antiguedad IN ('PERIODO_ACTUAL', 'SUMA_PERIODOS', 'PRIMERA_ALTA'));

-- La renumeración por antigüedad cambia muchos números en una transacción: el único se comprueba al
-- confirmar (si se aplaza) y no fila a fila.
ALTER TABLE hermano DROP CONSTRAINT uq_hermano_numero;
ALTER TABLE hermano ADD CONSTRAINT uq_hermano_numero UNIQUE (entidad_id, numero) DEFERRABLE INITIALLY IMMEDIATE;
