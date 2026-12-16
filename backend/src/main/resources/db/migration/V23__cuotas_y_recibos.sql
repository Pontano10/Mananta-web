-- Cuotas ordinarias y recibos (S27, ESPECIFICACION §7). Importes en NUMERIC(12,2); la cuota es ANUAL y
-- se puede fraccionar en 1, 2, 4 o 12 plazos (por entidad y, si hace falta, por hermano).

CREATE TABLE cuota_configuracion (
    entidad_id        UUID         NOT NULL,
    fraccionamiento   VARCHAR(12)  NOT NULL DEFAULT 'ANUAL',
    prorrateo_altas   BOOLEAN      NOT NULL DEFAULT false,
    actualizado       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado_por   UUID,
    CONSTRAINT pk_cuota_configuracion PRIMARY KEY (entidad_id),
    CONSTRAINT fk_cuota_configuracion_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_cuota_configuracion_usuario FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_cuota_configuracion_fracc CHECK (fraccionamiento IN ('ANUAL', 'SEMESTRAL', 'TRIMESTRAL', 'MENSUAL'))
);

CREATE TABLE cuota_importe (
    entidad_id         UUID          NOT NULL,
    ejercicio          INTEGER       NOT NULL,
    categoria_cuota_id UUID          NOT NULL,
    importe_anual      NUMERIC(12,2) NOT NULL,
    CONSTRAINT pk_cuota_importe PRIMARY KEY (entidad_id, ejercicio, categoria_cuota_id),
    CONSTRAINT fk_cuota_importe_categoria FOREIGN KEY (entidad_id, categoria_cuota_id)
        REFERENCES categoria_cuota (entidad_id, id),
    CONSTRAINT ck_cuota_importe CHECK (importe_anual >= 0 AND importe_anual <= 9999.99)
);

-- Fraccionamiento propio de un hermano; sin fila = el de la entidad.
CREATE TABLE cuota_fraccionamiento_hermano (
    entidad_id       UUID         NOT NULL,
    hermano_id       UUID         NOT NULL,
    fraccionamiento  VARCHAR(12)  NOT NULL,
    actualizado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado_por  UUID,
    CONSTRAINT pk_cuota_fracc_hermano PRIMARY KEY (entidad_id, hermano_id),
    CONSTRAINT fk_cuota_fracc_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_cuota_fracc_usuario FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_cuota_fracc_hermano CHECK (fraccionamiento IN ('ANUAL', 'SEMESTRAL', 'TRIMESTRAL', 'MENSUAL'))
);

CREATE TABLE recibo_generacion (
    id          UUID          NOT NULL,
    entidad_id  UUID          NOT NULL,
    ejercicio   INTEGER       NOT NULL,
    hasta_mes   INTEGER       NOT NULL,
    recibos     INTEGER       NOT NULL,
    total       NUMERIC(12,2) NOT NULL,
    creado      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por  UUID          NOT NULL,
    CONSTRAINT pk_recibo_generacion PRIMARY KEY (id),
    CONSTRAINT uq_recibo_generacion_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_recibo_generacion_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_recibo_generacion_usuario FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT ck_recibo_generacion_mes CHECK (hasta_mes BETWEEN 1 AND 12)
);

CREATE INDEX ix_recibo_generacion_entidad ON recibo_generacion (entidad_id, creado DESC);

CREATE TABLE recibo_contador (
    entidad_id  UUID    NOT NULL,
    ejercicio   INTEGER NOT NULL,
    ultimo      INTEGER NOT NULL,
    CONSTRAINT pk_recibo_contador PRIMARY KEY (entidad_id, ejercicio)
);

CREATE TABLE recibo (
    id                 UUID          NOT NULL,
    entidad_id         UUID          NOT NULL,
    ejercicio          INTEGER       NOT NULL,
    numero             INTEGER       NOT NULL,
    tipo               VARCHAR(15)   NOT NULL DEFAULT 'ORDINARIA',
    generacion_id      UUID          NOT NULL,
    hermano_id         UUID          NOT NULL,
    pagador_id         UUID          NOT NULL,
    categoria_cuota_id UUID          NOT NULL,
    fraccionamiento    VARCHAR(12)   NOT NULL,
    plazo              INTEGER       NOT NULL,
    plazos             INTEGER       NOT NULL,
    mes_inicio         INTEGER       NOT NULL,
    fecha_inicio       DATE          NOT NULL,
    fecha_fin          DATE          NOT NULL,
    concepto           VARCHAR(200)  NOT NULL,
    importe            NUMERIC(12,2) NOT NULL,
    prorrateado        BOOLEAN       NOT NULL DEFAULT false,
    forma_pago         VARCHAR(15)   NOT NULL,
    estado             VARCHAR(15)   NOT NULL DEFAULT 'PENDIENTE',
    creado             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por         UUID          NOT NULL,
    CONSTRAINT pk_recibo PRIMARY KEY (id),
    CONSTRAINT uq_recibo_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_recibo_numero UNIQUE (entidad_id, ejercicio, numero),
    CONSTRAINT fk_recibo_generacion FOREIGN KEY (entidad_id, generacion_id)
        REFERENCES recibo_generacion (entidad_id, id),
    CONSTRAINT fk_recibo_hermano FOREIGN KEY (entidad_id, hermano_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_recibo_pagador FOREIGN KEY (entidad_id, pagador_id) REFERENCES hermano (entidad_id, id),
    CONSTRAINT fk_recibo_categoria FOREIGN KEY (entidad_id, categoria_cuota_id)
        REFERENCES categoria_cuota (entidad_id, id),
    CONSTRAINT fk_recibo_usuario FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT ck_recibo_tipo CHECK (tipo IN ('ORDINARIA')),
    CONSTRAINT ck_recibo_importe CHECK (importe > 0),
    CONSTRAINT ck_recibo_mes CHECK (mes_inicio BETWEEN 1 AND 12 AND plazo BETWEEN 1 AND plazos),
    CONSTRAINT ck_recibo_forma CHECK (forma_pago IN ('DOMICILIACION', 'VENTANILLA')),
    CONSTRAINT ck_recibo_estado CHECK (estado IN ('PENDIENTE')),
    CONSTRAINT ck_recibo_fracc CHECK (fraccionamiento IN ('ANUAL', 'SEMESTRAL', 'TRIMESTRAL', 'MENSUAL'))
);

-- Idempotencia: un recibo ordinario por hermano y plazo de cada ejercicio.
CREATE UNIQUE INDEX uq_recibo_ordinario ON recibo (entidad_id, hermano_id, ejercicio, mes_inicio)
    WHERE tipo = 'ORDINARIA';
CREATE INDEX ix_recibo_ejercicio_mes ON recibo (entidad_id, ejercicio, mes_inicio, numero);
CREATE INDEX ix_recibo_pagador ON recibo (entidad_id, pagador_id);
CREATE INDEX ix_recibo_generacion_id ON recibo (entidad_id, generacion_id);
