-- Solo en pruebas: recurso de ejemplo para validar el kit de acceso cruzado (S05).
CREATE TABLE nota_prueba (
    id          UUID         NOT NULL,
    entidad_id  UUID         NOT NULL,
    texto       VARCHAR(200) NOT NULL,
    CONSTRAINT pk_nota_prueba PRIMARY KEY (id),
    CONSTRAINT fk_nota_prueba_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id)
);

CREATE INDEX ix_nota_prueba_entidad ON nota_prueba (entidad_id);
