-- S42: modelo 182. Datos de contacto del declarante en la configuración de Donativos e historial de los ficheros
-- generados (solo la huella: el fichero, con los NIF en claro, no se guarda).

ALTER TABLE donativos_configuracion
    ADD COLUMN contacto_nombre   VARCHAR(40),
    ADD COLUMN contacto_telefono VARCHAR(9),
    ADD CONSTRAINT ck_donativos_configuracion_telefono
        CHECK (contacto_telefono IS NULL OR contacto_telefono ~ '^[0-9]{9}$');

CREATE TABLE modelo182_generacion (
    id                     UUID          NOT NULL,
    entidad_id             UUID          NOT NULL,
    anio                   INTEGER       NOT NULL,
    justificante           VARCHAR(13)   NOT NULL,
    tipo                   VARCHAR(12)   NOT NULL,
    justificante_anterior  VARCHAR(13),
    registros              INTEGER       NOT NULL,
    importe                NUMERIC(14,2) NOT NULL,
    sha256                 VARCHAR(64)   NOT NULL,
    generado               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    generado_por           UUID          NOT NULL,
    CONSTRAINT pk_modelo182_generacion PRIMARY KEY (id),
    CONSTRAINT fk_modelo182_generacion_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_modelo182_generacion_usuario FOREIGN KEY (generado_por) REFERENCES usuario (id),
    CONSTRAINT ck_modelo182_generacion_tipo CHECK (tipo IN ('ORDINARIA', 'SUSTITUTIVA')),
    CONSTRAINT ck_modelo182_generacion_justificante CHECK (justificante ~ '^182[0-9]{10}$'),
    CONSTRAINT ck_modelo182_generacion_anterior CHECK (
        (tipo = 'ORDINARIA' AND justificante_anterior IS NULL)
        OR (tipo = 'SUSTITUTIVA' AND justificante_anterior ~ '^182[0-9]{10}$'))
);
CREATE INDEX ix_modelo182_generacion_entidad ON modelo182_generacion (entidad_id, anio, generado);
