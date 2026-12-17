-- Devoluciones de adeudos SEPA (S31, ESPECIFICACION §7). Un adeudo de una remesa cargada se marca como devuelto
-- (importando el pain.002 del banco o a mano): sus recibos pierden el cobro por domiciliación (anulado con motivo,
-- nunca borrado) y quedan DEVUELTO hasta que se vuelven a remesar, se cobran en ventanilla o se anulan. Los gastos
-- de devolución, si se cargan, son un recibo aparte de tipo GASTOS_DEVOLUCION.

-- Gastos de devolución que se proponen por defecto (0 = no se proponen).
ALTER TABLE cuota_configuracion ADD COLUMN gastos_devolucion NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE cuota_configuracion ADD CONSTRAINT ck_cuota_configuracion_gastos
    CHECK (gastos_devolucion >= 0 AND gastos_devolucion <= 100);

-- Cada fichero de devoluciones importado, por su huella: el mismo fichero no se aplica dos veces. El fichero no se
-- guarda (lleva datos bancarios de los deudores).
CREATE TABLE devolucion_importacion (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    huella          VARCHAR(64)   NOT NULL,
    formato         VARCHAR(20)   NOT NULL,
    nombre_fichero  VARCHAR(200),
    devoluciones    INTEGER       NOT NULL,
    incidencias     INTEGER       NOT NULL,
    importe         NUMERIC(12,2) NOT NULL,
    gastos          NUMERIC(12,2) NOT NULL DEFAULT 0,
    creado          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por      UUID          NOT NULL,
    CONSTRAINT pk_devolucion_importacion PRIMARY KEY (id),
    CONSTRAINT uq_devolucion_importacion_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_devolucion_importacion_huella UNIQUE (entidad_id, huella),
    CONSTRAINT fk_devolucion_importacion_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_devolucion_importacion_usuario FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT ck_devolucion_importacion_cifras CHECK (devoluciones >= 0 AND incidencias >= 0 AND importe >= 0
        AND gastos >= 0)
);

CREATE INDEX ix_devolucion_importacion_entidad ON devolucion_importacion (entidad_id, creado DESC);

-- Recibos: estado DEVUELTO (sin cobro vigente ni remesa en curso) y tipo GASTOS_DEVOLUCION.
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_estado;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado
    CHECK (estado IN ('PENDIENTE', 'PARCIAL', 'COBRADO', 'ANULADO', 'REMESADO', 'DEVUELTO'));
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_estado_cobrado;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado_cobrado CHECK (
    (estado = 'PENDIENTE' AND importe_cobrado = 0)
    OR (estado = 'PARCIAL' AND importe_cobrado > 0 AND importe_cobrado < importe)
    OR (estado = 'COBRADO' AND importe_cobrado = importe)
    OR (estado = 'REMESADO' AND importe_cobrado = 0 AND remesa_id IS NOT NULL)
    OR (estado = 'DEVUELTO' AND importe_cobrado = 0 AND remesa_id IS NULL)
    OR estado = 'ANULADO');

ALTER TABLE recibo ALTER COLUMN tipo TYPE VARCHAR(20);
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_tipo;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_tipo CHECK (tipo IN ('ORDINARIA', 'EXTRAORDINARIA', 'GASTOS_DEVOLUCION'));
ALTER TABLE recibo DROP CONSTRAINT ck_recibo_segun_tipo;
ALTER TABLE recibo ADD CONSTRAINT ck_recibo_segun_tipo CHECK (
    (tipo = 'ORDINARIA' AND generacion_id IS NOT NULL AND categoria_cuota_id IS NOT NULL
        AND fraccionamiento IS NOT NULL AND cuota_extraordinaria_id IS NULL)
    OR (tipo = 'EXTRAORDINARIA' AND cuota_extraordinaria_id IS NOT NULL AND generacion_id IS NULL
        AND categoria_cuota_id IS NULL AND fraccionamiento IS NULL)
    OR (tipo = 'GASTOS_DEVOLUCION' AND cuota_extraordinaria_id IS NULL AND generacion_id IS NULL
        AND categoria_cuota_id IS NULL AND fraccionamiento IS NULL));

-- Adeudos: la devolución (una sola vez por adeudo) y el recibo de gastos, si se cargó.
ALTER TABLE remesa_adeudo ADD COLUMN devuelto TIMESTAMPTZ;
ALTER TABLE remesa_adeudo ADD COLUMN devuelto_por UUID;
ALTER TABLE remesa_adeudo ADD COLUMN fecha_devolucion DATE;
ALTER TABLE remesa_adeudo ADD COLUMN motivo_devolucion VARCHAR(4);
ALTER TABLE remesa_adeudo ADD COLUMN origen_devolucion VARCHAR(11);
ALTER TABLE remesa_adeudo ADD COLUMN devolucion_importacion_id UUID;
ALTER TABLE remesa_adeudo ADD COLUMN recibo_gastos_id UUID;
ALTER TABLE remesa_adeudo ADD CONSTRAINT fk_remesa_adeudo_devuelto_por FOREIGN KEY (devuelto_por) REFERENCES usuario (id);
ALTER TABLE remesa_adeudo ADD CONSTRAINT fk_remesa_adeudo_importacion FOREIGN KEY (entidad_id, devolucion_importacion_id)
    REFERENCES devolucion_importacion (entidad_id, id);
ALTER TABLE remesa_adeudo ADD CONSTRAINT fk_remesa_adeudo_gastos FOREIGN KEY (entidad_id, recibo_gastos_id)
    REFERENCES recibo (entidad_id, id);
ALTER TABLE remesa_adeudo ADD CONSTRAINT ck_remesa_adeudo_devolucion CHECK (
    (devuelto IS NULL AND devuelto_por IS NULL AND fecha_devolucion IS NULL AND motivo_devolucion IS NULL
        AND origen_devolucion IS NULL AND devolucion_importacion_id IS NULL AND recibo_gastos_id IS NULL)
    OR (devuelto IS NOT NULL AND devuelto_por IS NOT NULL AND fecha_devolucion IS NOT NULL
        AND motivo_devolucion ~ '^[A-Z0-9]{4}$'
        AND ((origen_devolucion = 'IMPORTACION' AND devolucion_importacion_id IS NOT NULL)
            OR (origen_devolucion = 'MANUAL' AND devolucion_importacion_id IS NULL))));

-- Remesas: cuántos adeudos e importe se han devuelto.
ALTER TABLE remesa ADD COLUMN devueltos INTEGER NOT NULL DEFAULT 0;
ALTER TABLE remesa ADD COLUMN importe_devuelto NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE remesa ADD CONSTRAINT ck_remesa_devueltos CHECK (devueltos >= 0 AND devueltos <= adeudos
    AND importe_devuelto >= 0 AND importe_devuelto <= total AND (devueltos = 0 OR estado = 'CARGADA'));

CREATE INDEX ix_recibo_devuelto ON recibo (entidad_id, pagador_id) WHERE estado = 'DEVUELTO';
