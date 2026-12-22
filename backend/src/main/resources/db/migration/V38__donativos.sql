-- S41: donativos y certificados. Donantes (hermanos o terceros, con NIF), donativos dinerarios o en especie,
-- configuración del certificado anual y apunte automático de los donativos dinerarios en el libro (S33).

-- Donantes. NIF y domicilio cifrados; el NIF no se repite en la entidad (huella). Un hermano es donante una vez.
CREATE TABLE donante (
    id                 UUID          NOT NULL,
    entidad_id         UUID          NOT NULL,
    hermano_id         UUID,
    naturaleza         VARCHAR(10)   NOT NULL,
    nombre             VARCHAR(150)  NOT NULL,
    apellido1          VARCHAR(80),
    apellido2          VARCHAR(80),
    nif_cifrado        TEXT          NOT NULL,
    nif_huella         VARCHAR(64)   NOT NULL,
    domicilio_cifrado  TEXT,
    codigo_postal      VARCHAR(5),
    localidad          VARCHAR(100),
    correo             VARCHAR(254),
    nota               VARCHAR(500),
    archivado          BOOLEAN       NOT NULL DEFAULT false,
    version            BIGINT        NOT NULL DEFAULT 0,
    creado             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_donante PRIMARY KEY (id),
    CONSTRAINT uq_donante_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_donante_nif UNIQUE (entidad_id, nif_huella),
    CONSTRAINT fk_donante_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_donante_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id)
        ON DELETE SET NULL (hermano_id),
    CONSTRAINT ck_donante_naturaleza CHECK (naturaleza IN ('FISICA', 'JURIDICA')),
    CONSTRAINT ck_donante_apellidos CHECK (naturaleza = 'FISICA' OR (apellido1 IS NULL AND apellido2 IS NULL)),
    CONSTRAINT ck_donante_cp CHECK (codigo_postal IS NULL OR codigo_postal ~ '^[0-9]{5}$')
);
CREATE UNIQUE INDEX uq_donante_hermano ON donante (entidad_id, hermano_id) WHERE hermano_id IS NOT NULL;
CREATE INDEX ix_donante_nombre ON donante (entidad_id, lower(nombre));

-- Donativos. No se editan: se anulan con motivo (y su apunte del libro se rectifica).
CREATE TABLE donativo (
    id           UUID          NOT NULL,
    entidad_id   UUID          NOT NULL,
    donante_id   UUID          NOT NULL,
    fecha        DATE          NOT NULL,
    tipo         VARCHAR(10)   NOT NULL,
    importe      NUMERIC(12,2) NOT NULL,
    medio        VARCHAR(15),
    en_libro     BOOLEAN       NOT NULL DEFAULT false,
    descripcion  VARCHAR(500),
    documento    VARCHAR(200),
    concepto     VARCHAR(200),
    estado       VARCHAR(10)   NOT NULL DEFAULT 'VIGENTE',
    anulado      TIMESTAMPTZ,
    anulado_por  UUID,
    motivo       VARCHAR(500),
    creado       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por   UUID          NOT NULL,
    version      BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_donativo PRIMARY KEY (id),
    CONSTRAINT uq_donativo_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_donativo_donante FOREIGN KEY (entidad_id, donante_id) REFERENCES donante (entidad_id, id),
    CONSTRAINT fk_donativo_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_donativo_anulado_por FOREIGN KEY (anulado_por) REFERENCES usuario (id),
    CONSTRAINT ck_donativo_importe CHECK (importe > 0),
    CONSTRAINT ck_donativo_tipo CHECK (
        (tipo = 'DINERARIO' AND medio IN ('EFECTIVO', 'TRANSFERENCIA') AND descripcion IS NULL AND documento IS NULL)
        OR (tipo = 'ESPECIE' AND medio IS NULL AND NOT en_libro AND descripcion IS NOT NULL)),
    CONSTRAINT ck_donativo_estado CHECK ((estado = 'VIGENTE' AND anulado IS NULL AND motivo IS NULL)
        OR (estado = 'ANULADO' AND anulado IS NOT NULL AND motivo IS NOT NULL))
);
CREATE INDEX ix_donativo_fecha ON donativo (entidad_id, fecha);
CREATE INDEX ix_donativo_donante ON donativo (entidad_id, donante_id, fecha);

-- Configuración del certificado: una fila por entidad, creada al guardarla por primera vez.
CREATE TABLE donativos_configuracion (
    entidad_id       UUID          NOT NULL,
    regimen          VARCHAR(20)   NOT NULL,
    destino          VARCHAR(300)  NOT NULL,
    localidad_firma  VARCHAR(100)  NOT NULL,
    firmante_nombre  VARCHAR(150)  NOT NULL,
    firmante_cargo   VARCHAR(100)  NOT NULL,
    version          BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_donativos_configuracion PRIMARY KEY (entidad_id),
    CONSTRAINT fk_donativos_configuracion_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_donativos_configuracion_regimen CHECK (regimen IN ('IGLESIA_CATOLICA', 'LEY_49_2002', 'NO_ACOGIDA'))
);

-- Libro: ingreso automático por donativo dinerario y su rectificación al anularlo.
ALTER TABLE movimiento ADD COLUMN donativo_id UUID;
ALTER TABLE movimiento ADD CONSTRAINT fk_movimiento_donativo FOREIGN KEY (entidad_id, donativo_id)
    REFERENCES donativo (entidad_id, id);
ALTER TABLE movimiento DROP CONSTRAINT ck_movimiento_origen;
ALTER TABLE movimiento ADD CONSTRAINT ck_movimiento_origen
    CHECK (origen IN ('MANUAL', 'COBRO', 'REMESA', 'RECTIFICACION', 'FACTURA', 'DONATIVO'));
ALTER TABLE movimiento DROP CONSTRAINT ck_movimiento_segun_origen;
ALTER TABLE movimiento ADD CONSTRAINT ck_movimiento_segun_origen CHECK (
    (origen = 'MANUAL' AND cobro_id IS NULL AND remesa_id IS NULL AND rectifica_id IS NULL AND pago_factura_id IS NULL
        AND donativo_id IS NULL)
    OR (origen = 'COBRO' AND tipo = 'INGRESO' AND cobro_id IS NOT NULL AND remesa_id IS NULL AND rectifica_id IS NULL
        AND pago_factura_id IS NULL AND donativo_id IS NULL)
    OR (origen = 'REMESA' AND tipo = 'INGRESO' AND remesa_id IS NOT NULL AND cobro_id IS NULL AND rectifica_id IS NULL
        AND pago_factura_id IS NULL AND donativo_id IS NULL)
    OR (origen = 'RECTIFICACION' AND tipo = 'INGRESO' AND cobro_id IS NOT NULL AND rectifica_id IS NOT NULL
        AND pago_factura_id IS NULL AND donativo_id IS NULL)
    OR (origen = 'FACTURA' AND tipo = 'GASTO' AND pago_factura_id IS NOT NULL AND cobro_id IS NULL AND remesa_id IS NULL
        AND rectifica_id IS NULL AND donativo_id IS NULL)
    OR (origen = 'RECTIFICACION' AND tipo = 'GASTO' AND pago_factura_id IS NOT NULL AND rectifica_id IS NOT NULL
        AND cobro_id IS NULL AND remesa_id IS NULL AND donativo_id IS NULL)
    OR (origen = 'DONATIVO' AND tipo = 'INGRESO' AND donativo_id IS NOT NULL AND cobro_id IS NULL AND remesa_id IS NULL
        AND rectifica_id IS NULL AND pago_factura_id IS NULL)
    OR (origen = 'RECTIFICACION' AND tipo = 'INGRESO' AND donativo_id IS NOT NULL AND rectifica_id IS NOT NULL
        AND cobro_id IS NULL AND remesa_id IS NULL AND pago_factura_id IS NULL));
-- Exactamente un ingreso por donativo y una rectificación como mucho.
CREATE UNIQUE INDEX uq_movimiento_donativo ON movimiento (entidad_id, donativo_id) WHERE origen = 'DONATIVO';
CREATE UNIQUE INDEX uq_movimiento_rectificacion_donativo ON movimiento (entidad_id, donativo_id)
    WHERE origen = 'RECTIFICACION' AND donativo_id IS NOT NULL;

-- Categoría de sistema DONATIVOS: la inicial «Donativos» (PGC 723) pasa a serlo donde ya exista sin archivar.
ALTER TABLE categoria_movimiento DROP CONSTRAINT ck_categoria_movimiento_sistema;
ALTER TABLE categoria_movimiento ADD CONSTRAINT ck_categoria_movimiento_sistema CHECK (sistema IS NULL
    OR (tipo = 'INGRESO' AND NOT archivada
        AND sistema IN ('CUOTAS_ORDINARIAS', 'CUOTAS_EXTRAORDINARIAS', 'GASTOS_DEVOLUCION', 'RESERVAS', 'DONATIVOS')));
UPDATE categoria_movimiento c SET sistema = 'DONATIVOS', version = version + 1
  FROM (SELECT DISTINCT ON (entidad_id) id FROM categoria_movimiento
         WHERE tipo = 'INGRESO' AND sistema IS NULL AND NOT archivada AND lower(nombre) = 'donativos'
         ORDER BY entidad_id, orden, id) d
 WHERE c.id = d.id
   AND NOT EXISTS (SELECT 1 FROM categoria_movimiento x WHERE x.entidad_id = c.entidad_id AND x.sistema = 'DONATIVOS');
