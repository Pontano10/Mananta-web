-- Solo en pruebas: recurso de ejemplo con un dato sensible cifrado y su huella de búsqueda (S06).
CREATE TABLE ficha_prueba (
    id          UUID         NOT NULL,
    entidad_id  UUID         NOT NULL,
    alias       VARCHAR(100) NOT NULL,
    dni         TEXT,
    dni_huella  VARCHAR(64),
    CONSTRAINT pk_ficha_prueba PRIMARY KEY (id),
    CONSTRAINT fk_ficha_prueba_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id)
);

CREATE INDEX ix_ficha_prueba_huella ON ficha_prueba (entidad_id, dni_huella);
