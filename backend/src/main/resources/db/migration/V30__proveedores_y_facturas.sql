-- S34: proveedores y facturas recibidas. Pagar una factura deja exactamente un gasto en el libro (origen FACTURA);
-- deshacer el pago deja una rectificación negativa sin tocar el gasto original, como los cobros de S33.

-- Días de antelación del aviso de vencimiento por correo (0 = sin correo).
ALTER TABLE cuota_configuracion ADD COLUMN aviso_facturas_dias INTEGER NOT NULL DEFAULT 7;
ALTER TABLE cuota_configuracion ADD CONSTRAINT ck_cuota_configuracion_aviso_facturas
    CHECK (aviso_facturas_dias BETWEEN 0 AND 60);

-- Proveedores. NIF, teléfono e IBAN cifrados (un autónomo es persona física); el NIF no se repite (huella).
CREATE TABLE proveedor (
    id                UUID          NOT NULL,
    entidad_id        UUID          NOT NULL,
    nombre            VARCHAR(120)  NOT NULL,
    nif_cifrado       TEXT,
    nif_huella        VARCHAR(64),
    correo            VARCHAR(254),
    telefono_cifrado  TEXT,
    iban_cifrado      TEXT,
    iban_final        VARCHAR(4),
    categoria_id      UUID,
    nota              VARCHAR(500),
    archivado         BOOLEAN       NOT NULL DEFAULT false,
    version           BIGINT        NOT NULL DEFAULT 0,
    creado            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_proveedor PRIMARY KEY (id),
    CONSTRAINT uq_proveedor_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_proveedor_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_proveedor_categoria FOREIGN KEY (entidad_id, categoria_id) REFERENCES categoria_movimiento (entidad_id, id),
    CONSTRAINT ck_proveedor_nif CHECK ((nif_cifrado IS NULL) = (nif_huella IS NULL)),
    CONSTRAINT ck_proveedor_iban CHECK ((iban_cifrado IS NULL) = (iban_final IS NULL))
);
CREATE UNIQUE INDEX uq_proveedor_nif ON proveedor (entidad_id, nif_huella) WHERE nif_huella IS NOT NULL;
CREATE INDEX ix_proveedor_nombre ON proveedor (entidad_id, lower(nombre));

-- Facturas recibidas. Una pendiente se edita; pagada o anulada solo cambian la nota y el fichero.
CREATE TABLE factura_recibida (
    id                 UUID          NOT NULL,
    entidad_id         UUID          NOT NULL,
    proveedor_id       UUID          NOT NULL,
    numero             VARCHAR(40)   NOT NULL,
    fecha_emision      DATE          NOT NULL,
    fecha_vencimiento  DATE          NOT NULL,
    concepto           VARCHAR(200)  NOT NULL,
    categoria_id       UUID          NOT NULL,
    importe            NUMERIC(12,2) NOT NULL,
    nota               VARCHAR(500),
    fichero_id         UUID,
    estado             VARCHAR(10)   NOT NULL DEFAULT 'PENDIENTE',
    motivo_anulacion   VARCHAR(300),
    anulada            TIMESTAMPTZ,
    anulada_por        UUID,
    aviso_plazo        TIMESTAMPTZ,
    aviso_vencida      TIMESTAMPTZ,
    creado             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por         UUID          NOT NULL,
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_factura_recibida PRIMARY KEY (id),
    CONSTRAINT uq_factura_recibida_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_factura_recibida_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_factura_recibida_proveedor FOREIGN KEY (entidad_id, proveedor_id) REFERENCES proveedor (entidad_id, id),
    CONSTRAINT fk_factura_recibida_categoria FOREIGN KEY (entidad_id, categoria_id)
        REFERENCES categoria_movimiento (entidad_id, id),
    -- Diferida: el registro del fichero lo guarda JPA y se escribe al confirmar la transacción.
    CONSTRAINT fk_factura_recibida_fichero FOREIGN KEY (entidad_id, fichero_id) REFERENCES fichero (entidad_id, id)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT fk_factura_recibida_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_factura_recibida_anulada_por FOREIGN KEY (anulada_por) REFERENCES usuario (id),
    CONSTRAINT ck_factura_recibida_estado CHECK (estado IN ('PENDIENTE', 'PAGADA', 'ANULADA')),
    CONSTRAINT ck_factura_recibida_importe CHECK (importe > 0),
    CONSTRAINT ck_factura_recibida_fechas CHECK (fecha_vencimiento >= fecha_emision),
    CONSTRAINT ck_factura_recibida_anulacion CHECK ((estado = 'ANULADA') = (motivo_anulacion IS NOT NULL AND anulada IS NOT NULL))
);
CREATE UNIQUE INDEX uq_factura_recibida_numero ON factura_recibida (entidad_id, proveedor_id, lower(numero));
CREATE INDEX ix_factura_recibida_vencimiento ON factura_recibida (entidad_id, estado, fecha_vencimiento);
-- La tarea diaria de avisos recorre las pendientes de todas las entidades.
CREATE INDEX ix_factura_recibida_pendientes ON factura_recibida (fecha_vencimiento) WHERE estado = 'PENDIENTE';

-- Pagos de facturas. Nunca hay dos pagos vigentes de la misma factura, ni con peticiones simultáneas.
CREATE TABLE pago_factura (
    id            UUID          NOT NULL,
    entidad_id    UUID          NOT NULL,
    factura_id    UUID          NOT NULL,
    fecha         DATE          NOT NULL,
    cuenta_id     UUID          NOT NULL,
    importe       NUMERIC(12,2) NOT NULL,
    nota          VARCHAR(500),
    estado        VARCHAR(10)   NOT NULL DEFAULT 'VIGENTE',
    motivo        VARCHAR(300),
    deshecho      TIMESTAMPTZ,
    deshecho_por  UUID,
    creado        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por    UUID          NOT NULL,
    CONSTRAINT pk_pago_factura PRIMARY KEY (id),
    CONSTRAINT uq_pago_factura_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_pago_factura_factura FOREIGN KEY (entidad_id, factura_id) REFERENCES factura_recibida (entidad_id, id),
    CONSTRAINT fk_pago_factura_cuenta FOREIGN KEY (entidad_id, cuenta_id) REFERENCES cuenta_tesoreria (entidad_id, id),
    CONSTRAINT fk_pago_factura_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_pago_factura_deshecho_por FOREIGN KEY (deshecho_por) REFERENCES usuario (id),
    CONSTRAINT ck_pago_factura_importe CHECK (importe > 0),
    CONSTRAINT ck_pago_factura_estado CHECK ((estado = 'VIGENTE' AND deshecho IS NULL AND motivo IS NULL)
        OR (estado = 'DESHECHO' AND deshecho IS NOT NULL AND motivo IS NOT NULL))
);
CREATE UNIQUE INDEX uq_pago_factura_vigente ON pago_factura (entidad_id, factura_id) WHERE estado = 'VIGENTE';
CREATE INDEX ix_pago_factura_factura ON pago_factura (entidad_id, factura_id);

-- Libro: gasto automático por pago de factura y su rectificación.
ALTER TABLE movimiento ADD COLUMN pago_factura_id UUID;
ALTER TABLE movimiento ADD CONSTRAINT fk_movimiento_pago_factura FOREIGN KEY (entidad_id, pago_factura_id)
    REFERENCES pago_factura (entidad_id, id);
ALTER TABLE movimiento DROP CONSTRAINT ck_movimiento_origen;
ALTER TABLE movimiento ADD CONSTRAINT ck_movimiento_origen
    CHECK (origen IN ('MANUAL', 'COBRO', 'REMESA', 'RECTIFICACION', 'FACTURA'));
ALTER TABLE movimiento DROP CONSTRAINT ck_movimiento_segun_origen;
ALTER TABLE movimiento ADD CONSTRAINT ck_movimiento_segun_origen CHECK (
    (origen = 'MANUAL' AND cobro_id IS NULL AND remesa_id IS NULL AND rectifica_id IS NULL AND pago_factura_id IS NULL)
    OR (origen = 'COBRO' AND tipo = 'INGRESO' AND cobro_id IS NOT NULL AND remesa_id IS NULL AND rectifica_id IS NULL
        AND pago_factura_id IS NULL)
    OR (origen = 'REMESA' AND tipo = 'INGRESO' AND remesa_id IS NOT NULL AND cobro_id IS NULL AND rectifica_id IS NULL
        AND pago_factura_id IS NULL)
    OR (origen = 'RECTIFICACION' AND tipo = 'INGRESO' AND cobro_id IS NOT NULL AND rectifica_id IS NOT NULL
        AND pago_factura_id IS NULL)
    OR (origen = 'FACTURA' AND tipo = 'GASTO' AND pago_factura_id IS NOT NULL AND cobro_id IS NULL AND remesa_id IS NULL
        AND rectifica_id IS NULL)
    OR (origen = 'RECTIFICACION' AND tipo = 'GASTO' AND pago_factura_id IS NOT NULL AND rectifica_id IS NOT NULL
        AND cobro_id IS NULL AND remesa_id IS NULL));
-- Exactamente un gasto por pago y una rectificación como mucho.
CREATE UNIQUE INDEX uq_movimiento_pago_factura ON movimiento (entidad_id, pago_factura_id) WHERE origen = 'FACTURA';
CREATE UNIQUE INDEX uq_movimiento_rectificacion_pago ON movimiento (entidad_id, pago_factura_id)
    WHERE origen = 'RECTIFICACION' AND pago_factura_id IS NOT NULL;
