-- S43: facturas emitidas por la entidad con VeriFactu. El módulo se entrega apagado en toda la aplicación
-- (mananta.facturacion.habilitada). «entorno» separa las facturas de ensayo (PRUEBAS) de las reales: tienen
-- numeración y cadena propias, para que un ensayo no deje huecos ni se mezcle con lo declarado a Hacienda.

-- Cadena de registros de cada entidad. Su fila se bloquea al emitir: ordena numeración y huellas.
CREATE TABLE factura_cadena (
    entidad_id        UUID         NOT NULL,
    entorno           VARCHAR(10)  NOT NULL,
    secuencia         BIGINT       NOT NULL DEFAULT 0,
    ultimo_nif        VARCHAR(9),
    ultimo_numero     VARCHAR(60),
    ultima_fecha      DATE,
    ultima_huella     CHAR(64),
    ultimo_momento    TIMESTAMPTZ,
    proximo_envio     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    ultimo_envio      TIMESTAMPTZ,
    fallos            INTEGER      NOT NULL DEFAULT 0,
    incidencia        VARCHAR(500),
    CONSTRAINT pk_factura_cadena PRIMARY KEY (entidad_id, entorno),
    CONSTRAINT fk_factura_cadena_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_factura_cadena_entorno CHECK (entorno IN ('PRUEBAS', 'PRODUCCION')),
    CONSTRAINT ck_factura_cadena_ultimo CHECK ((secuencia = 0) = (ultima_huella IS NULL))
);

-- Contadores de numeración: una serie por tipo de factura y año.
CREATE TABLE factura_serie (
    entidad_id  UUID         NOT NULL,
    entorno     VARCHAR(10)  NOT NULL,
    serie       VARCHAR(1)   NOT NULL,
    anio        INTEGER      NOT NULL,
    ultimo      INTEGER      NOT NULL DEFAULT 0,
    CONSTRAINT pk_factura_serie PRIMARY KEY (entidad_id, entorno, serie, anio),
    CONSTRAINT fk_factura_serie_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_factura_serie CHECK (serie IN ('F', 'S', 'R'))
);

-- Facturas emitidas. No se editan ni se borran: se rectifican o se anulan. Los datos del emisor y del destinatario
-- son los del día de la expedición. NIF y domicilio del destinatario, cifrados.
CREATE TABLE factura_emitida (
    id                              UUID          NOT NULL,
    entidad_id                      UUID          NOT NULL,
    entorno                         VARCHAR(10)   NOT NULL,
    numero                          VARCHAR(20)   NOT NULL,
    tipo                            VARCHAR(2)    NOT NULL,
    fecha_expedicion                DATE          NOT NULL,
    fecha_operacion                 DATE,
    emisor_nif                      VARCHAR(9)    NOT NULL,
    emisor_nombre                   VARCHAR(120)  NOT NULL,
    emisor_domicilio                VARCHAR(400)  NOT NULL,
    destinatario_nombre             VARCHAR(120),
    destinatario_nif_cifrado        TEXT,
    destinatario_domicilio_cifrado  TEXT,
    base_total                      NUMERIC(12,2) NOT NULL,
    cuota_total                     NUMERIC(12,2) NOT NULL,
    importe_total                   NUMERIC(12,2) NOT NULL,
    rectifica_id                    UUID,
    motivo_rectificacion            VARCHAR(500),
    estado                          VARCHAR(10)   NOT NULL DEFAULT 'VIGENTE',
    anulada                         TIMESTAMPTZ,
    anulada_por                     UUID,
    motivo_anulacion                VARCHAR(500),
    clave_idempotencia              UUID          NOT NULL,
    creado                          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por                      UUID          NOT NULL,
    CONSTRAINT pk_factura_emitida PRIMARY KEY (id),
    CONSTRAINT uq_factura_emitida_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_factura_emitida_numero UNIQUE (entidad_id, entorno, numero),
    CONSTRAINT uq_factura_emitida_idempotencia UNIQUE (entidad_id, clave_idempotencia),
    CONSTRAINT fk_factura_emitida_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_factura_emitida_rectifica FOREIGN KEY (entidad_id, rectifica_id)
        REFERENCES factura_emitida (entidad_id, id),
    CONSTRAINT fk_factura_emitida_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_factura_emitida_anulada_por FOREIGN KEY (anulada_por) REFERENCES usuario (id),
    CONSTRAINT ck_factura_emitida_entorno CHECK (entorno IN ('PRUEBAS', 'PRODUCCION')),
    CONSTRAINT ck_factura_emitida_tipo CHECK (tipo IN ('F1', 'F2', 'R1', 'R4', 'R5')),
    CONSTRAINT ck_factura_emitida_total CHECK (importe_total = base_total + cuota_total),
    CONSTRAINT ck_factura_emitida_rectifica CHECK ((tipo IN ('R1', 'R4', 'R5')) = (rectifica_id IS NOT NULL)
        AND (rectifica_id IS NULL) = (motivo_rectificacion IS NULL)),
    CONSTRAINT ck_factura_emitida_destinatario CHECK (
        (tipo IN ('F2', 'R5') AND destinatario_nombre IS NULL AND destinatario_nif_cifrado IS NULL
            AND destinatario_domicilio_cifrado IS NULL)
        OR (tipo IN ('F1', 'R1', 'R4') AND destinatario_nombre IS NOT NULL AND destinatario_nif_cifrado IS NOT NULL
            AND destinatario_domicilio_cifrado IS NOT NULL)),
    CONSTRAINT ck_factura_emitida_estado CHECK (
        (estado = 'VIGENTE' AND anulada IS NULL AND anulada_por IS NULL AND motivo_anulacion IS NULL)
        OR (estado = 'ANULADA' AND anulada IS NOT NULL AND anulada_por IS NOT NULL AND motivo_anulacion IS NOT NULL))
);
CREATE INDEX ix_factura_emitida_fecha ON factura_emitida (entidad_id, entorno, fecha_expedicion DESC);
CREATE INDEX ix_factura_emitida_rectifica ON factura_emitida (entidad_id, rectifica_id)
    WHERE rectifica_id IS NOT NULL;

CREATE TABLE factura_emitida_linea (
    entidad_id   UUID          NOT NULL,
    factura_id   UUID          NOT NULL,
    orden        INTEGER       NOT NULL,
    descripcion  VARCHAR(200)  NOT NULL,
    base         NUMERIC(12,2) NOT NULL,
    tratamiento  VARCHAR(15)   NOT NULL,
    CONSTRAINT pk_factura_emitida_linea PRIMARY KEY (factura_id, orden),
    CONSTRAINT fk_factura_emitida_linea_factura FOREIGN KEY (entidad_id, factura_id)
        REFERENCES factura_emitida (entidad_id, id),
    CONSTRAINT ck_factura_emitida_linea_base CHECK (base <> 0),
    CONSTRAINT ck_factura_emitida_linea_tratamiento
        CHECK (tratamiento IN ('IVA_21', 'IVA_10', 'IVA_4', 'EXENTA_ART_20'))
);

-- Registros de facturación (alta y anulación) encadenados por su huella. El XML lleva el NIF del destinatario: cifrado.
CREATE TABLE factura_registro (
    id              UUID          NOT NULL,
    entidad_id      UUID          NOT NULL,
    entorno         VARCHAR(10)   NOT NULL,
    secuencia       BIGINT        NOT NULL,
    factura_id      UUID          NOT NULL,
    tipo            VARCHAR(10)   NOT NULL,
    momento         TIMESTAMPTZ   NOT NULL,
    huella          CHAR(64)      NOT NULL,
    huella_anterior CHAR(64),
    xml_cifrado     TEXT          NOT NULL,
    estado          VARCHAR(25)   NOT NULL DEFAULT 'PENDIENTE',
    intentos        INTEGER       NOT NULL DEFAULT 0,
    codigo_error    VARCHAR(20),
    error           VARCHAR(1500),
    csv             VARCHAR(100),
    respondido      TIMESTAMPTZ,
    CONSTRAINT pk_factura_registro PRIMARY KEY (id),
    CONSTRAINT uq_factura_registro_secuencia UNIQUE (entidad_id, entorno, secuencia),
    CONSTRAINT fk_factura_registro_factura FOREIGN KEY (entidad_id, factura_id)
        REFERENCES factura_emitida (entidad_id, id),
    CONSTRAINT fk_factura_registro_cadena FOREIGN KEY (entidad_id, entorno)
        REFERENCES factura_cadena (entidad_id, entorno),
    CONSTRAINT ck_factura_registro_tipo CHECK (tipo IN ('ALTA', 'ANULACION')),
    CONSTRAINT ck_factura_registro_primero CHECK ((secuencia = 1) = (huella_anterior IS NULL)),
    CONSTRAINT ck_factura_registro_estado
        CHECK (estado IN ('PENDIENTE', 'ACEPTADO', 'ACEPTADO_CON_ERRORES', 'RECHAZADO')),
    CONSTRAINT ck_factura_registro_respondido CHECK ((estado = 'PENDIENTE') = (respondido IS NULL))
);
CREATE INDEX ix_factura_registro_factura ON factura_registro (entidad_id, factura_id, secuencia DESC);
CREATE INDEX ix_factura_registro_pendiente ON factura_registro (entorno, entidad_id, secuencia)
    WHERE estado = 'PENDIENTE';

-- Inalterabilidad (RD 1007/2023, art. 8): lo expedido no se cambia ni se borra, ni siquiera por un error del programa.
CREATE FUNCTION factura_inalterable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Las facturas emitidas y sus registros no se borran' USING ERRCODE = '23001';
    END IF;
    IF TG_TABLE_NAME = 'factura_emitida' THEN
        IF OLD.estado = 'ANULADA'
           OR (to_jsonb(NEW) - ARRAY['estado', 'anulada', 'anulada_por', 'motivo_anulacion'])
              IS DISTINCT FROM (to_jsonb(OLD) - ARRAY['estado', 'anulada', 'anulada_por', 'motivo_anulacion']) THEN
            RAISE EXCEPTION 'Una factura emitida no se modifica' USING ERRCODE = '23001';
        END IF;
    ELSIF TG_TABLE_NAME = 'factura_registro' THEN
        IF OLD.estado <> 'PENDIENTE'
           OR (to_jsonb(NEW) - ARRAY['estado', 'intentos', 'codigo_error', 'error', 'csv', 'respondido'])
              IS DISTINCT FROM
              (to_jsonb(OLD) - ARRAY['estado', 'intentos', 'codigo_error', 'error', 'csv', 'respondido']) THEN
            RAISE EXCEPTION 'Un registro de facturación no se modifica' USING ERRCODE = '23001';
        END IF;
    ELSE
        RAISE EXCEPTION 'Una factura emitida no se modifica' USING ERRCODE = '23001';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER tr_factura_emitida_inalterable BEFORE UPDATE OR DELETE ON factura_emitida
    FOR EACH ROW EXECUTE FUNCTION factura_inalterable();
CREATE TRIGGER tr_factura_emitida_linea_inalterable BEFORE UPDATE OR DELETE ON factura_emitida_linea
    FOR EACH ROW EXECUTE FUNCTION factura_inalterable();
CREATE TRIGGER tr_factura_registro_inalterable BEFORE UPDATE OR DELETE ON factura_registro
    FOR EACH ROW EXECUTE FUNCTION factura_inalterable();
