-- S37: solicitud y aprobación de reservas. Un hermano pide un espacio en una fecha y franja; quien gestiona
-- Reservas la aprueba (con recibo si tiene coste y evento «ocupado» en el calendario) o la rechaza.

-- Para la restricción de exclusión con igualdad de UUID y solape de rangos (extensión de confianza).
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE reserva (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    espacio_id      UUID          NOT NULL,
    franja_id       UUID          NOT NULL,
    hermano_id      UUID          NOT NULL,
    solicitado_por  UUID          NOT NULL,
    fecha           DATE          NOT NULL,
    -- Copia de la franja al pedir: cambiarla después no altera las reservas ya pedidas.
    franja_nombre   VARCHAR(60)   NOT NULL,
    tipo_franja     VARCHAR(12)   NOT NULL,
    hora_inicio     TIME,
    hora_fin        TIME,
    inicio          TIMESTAMPTZ   NOT NULL,
    fin             TIMESTAMPTZ   NOT NULL,
    importe         NUMERIC(12,2),
    uso             VARCHAR(300)  NOT NULL,
    personas        INTEGER,
    estado          VARCHAR(10)   NOT NULL DEFAULT 'PENDIENTE',
    motivo          VARCHAR(300),
    sin_coste       BOOLEAN       NOT NULL DEFAULT false,
    resuelta        TIMESTAMPTZ,
    resuelta_por    UUID,
    recibo_id       UUID,
    evento_id       UUID,
    version         BIGINT        NOT NULL DEFAULT 0,
    creado          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_reserva PRIMARY KEY (id),
    CONSTRAINT uq_reserva_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_reserva_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_reserva_espacio FOREIGN KEY (entidad_id, espacio_id) REFERENCES espacio (entidad_id, id),
    CONSTRAINT fk_reserva_franja FOREIGN KEY (entidad_id, franja_id) REFERENCES franja_espacio (entidad_id, id),
    CONSTRAINT fk_reserva_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_reserva_solicitado_por FOREIGN KEY (solicitado_por) REFERENCES usuario (id),
    CONSTRAINT fk_reserva_resuelta_por FOREIGN KEY (resuelta_por) REFERENCES usuario (id),
    CONSTRAINT fk_reserva_recibo FOREIGN KEY (entidad_id, recibo_id) REFERENCES recibo (entidad_id, id),
    CONSTRAINT fk_reserva_evento FOREIGN KEY (entidad_id, evento_id) REFERENCES evento (entidad_id, id),
    CONSTRAINT ck_reserva_estado CHECK (estado IN ('PENDIENTE', 'APROBADA', 'RECHAZADA', 'CANCELADA')),
    CONSTRAINT ck_reserva_tipo CHECK (tipo_franja IN ('DIA_COMPLETO', 'MEDIO_DIA', 'HORAS')),
    CONSTRAINT ck_reserva_horas CHECK (
        (tipo_franja = 'DIA_COMPLETO' AND hora_inicio IS NULL AND hora_fin IS NULL)
        OR (tipo_franja <> 'DIA_COMPLETO' AND hora_inicio IS NOT NULL AND hora_fin IS NOT NULL
            AND hora_fin > hora_inicio)),
    CONSTRAINT ck_reserva_rango CHECK (fin > inicio),
    CONSTRAINT ck_reserva_importe CHECK (importe IS NULL OR importe > 0),
    CONSTRAINT ck_reserva_personas CHECK (personas IS NULL OR personas BETWEEN 1 AND 10000),
    CONSTRAINT ck_reserva_resolucion CHECK ((estado = 'PENDIENTE') = (resuelta IS NULL)),
    CONSTRAINT ck_reserva_motivo CHECK (estado <> 'RECHAZADA' OR motivo IS NOT NULL),
    -- Red de seguridad: dos reservas aprobadas del mismo espacio no pueden solaparse, ni con peticiones a la vez.
    CONSTRAINT ex_reserva_aprobada_solape EXCLUDE USING gist (
        entidad_id WITH =, espacio_id WITH =, tstzrange(inicio, fin) WITH &&) WHERE (estado = 'APROBADA')
);

CREATE INDEX ix_reserva_estado ON reserva (entidad_id, estado, fecha);
CREATE INDEX ix_reserva_hermano ON reserva (entidad_id, hermano_id, fecha DESC);
CREATE INDEX ix_reserva_espacio ON reserva (entidad_id, espacio_id, inicio);
CREATE INDEX ix_reserva_franja ON reserva (entidad_id, franja_id);

-- Recibos de reservas (sus cobros van a la categoría de sistema RESERVAS del libro).
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_tipo;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_tipo
    CHECK (tipo IN ('ORDINARIA', 'EXTRAORDINARIA', 'GASTOS_DEVOLUCION', 'RESERVA'));
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_segun_tipo;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_segun_tipo CHECK (
    (tipo = 'ORDINARIA' AND generacion_id IS NOT NULL AND categoria_cuota_id IS NOT NULL
        AND fraccionamiento IS NOT NULL AND cuota_extraordinaria_id IS NULL)
    OR (tipo = 'EXTRAORDINARIA' AND cuota_extraordinaria_id IS NOT NULL AND generacion_id IS NULL
        AND categoria_cuota_id IS NULL AND fraccionamiento IS NULL)
    OR (tipo IN ('GASTOS_DEVOLUCION', 'RESERVA') AND cuota_extraordinaria_id IS NULL AND generacion_id IS NULL
        AND categoria_cuota_id IS NULL AND fraccionamiento IS NULL));

ALTER TABLE categoria_movimiento DROP CONSTRAINT ck_categoria_movimiento_sistema;
ALTER TABLE categoria_movimiento ADD CONSTRAINT ck_categoria_movimiento_sistema CHECK (sistema IS NULL
    OR (tipo = 'INGRESO' AND NOT archivada
        AND sistema IN ('CUOTAS_ORDINARIAS', 'CUOTAS_EXTRAORDINARIAS', 'GASTOS_DEVOLUCION', 'RESERVAS')));

-- Eventos «ocupado» de las reservas aprobadas: se crean y se retiran desde Reservas.
ALTER TABLE evento DROP CONSTRAINT ck_evento_origen;
ALTER TABLE evento ADD CONSTRAINT ck_evento_origen CHECK (origen IN ('MANUAL', 'CONVOCATORIA', 'RESERVA'));

-- Decisión del responsable (S37): Secretaría aprueba reservas, así que pasa a EDITAR en Reservas. Solo en las
-- entidades cuyo perfil Secretaría nunca se cambió en la matriz (no hay auditoría «permisos.cambiar»).
UPDATE permiso_perfil pp SET nivel = 'EDITAR', actualizado = now()
  FROM perfil p
 WHERE p.id = pp.perfil_id AND p.tipo = 'BASE' AND p.codigo = 'SECRETARIA'
   AND pp.modulo = 'RESERVAS' AND pp.nivel = 'VER'
   AND NOT EXISTS (SELECT 1 FROM auditoria a WHERE a.accion = 'permisos.cambiar'
                      AND a.recurso_id = p.id::text);
