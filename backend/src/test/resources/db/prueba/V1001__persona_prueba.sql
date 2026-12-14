-- Solo en pruebas: recurso de ejemplo con un dato cifrado y su huella de búsqueda (S06).
CREATE TABLE persona_prueba (
    id          UUID         NOT NULL,
    entidad_id  UUID         NOT NULL,
    nombre      VARCHAR(100) NOT NULL,
    dni         TEXT,
    dni_huella  VARCHAR(64),
    CONSTRAINT pk_persona_prueba PRIMARY KEY (id),
    CONSTRAINT fk_persona_prueba_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id)
);

CREATE INDEX ix_persona_prueba_huella ON persona_prueba (entidad_id, dni_huella);
