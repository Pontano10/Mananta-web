-- Configuración de la entidad por su Administrador (S10).

-- Dirección a la que llegan las respuestas a los correos de la entidad (cabecera Reply-To).
ALTER TABLE entidad
    ADD COLUMN email_respuesta VARCHAR(254);

-- Módulos opcionales de cada entidad. Sin fila, el módulo está desactivado: así empieza toda entidad.
-- Los módulos no opcionales están siempre activos y no aparecen aquí.
CREATE TABLE entidad_modulo (
    id          UUID        NOT NULL,
    entidad_id  UUID        NOT NULL,
    modulo      VARCHAR(30) NOT NULL,
    activo      BOOLEAN     NOT NULL,
    actualizado TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_entidad_modulo PRIMARY KEY (id),
    CONSTRAINT fk_entidad_modulo_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT uq_entidad_modulo UNIQUE (entidad_id, modulo),
    CONSTRAINT ck_entidad_modulo CHECK (modulo IN ('RESERVAS', 'DONATIVOS', 'FACTURACION'))
);
