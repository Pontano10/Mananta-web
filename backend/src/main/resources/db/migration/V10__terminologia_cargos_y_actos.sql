-- Terminología, cargos y actos por tipo de entidad (S11).

-- Nombre propio de la sede. Vacío: el del tipo («cuartel» en corporación, «casa hermandad» en cofradía),
-- que sale de los ficheros de traducción.
ALTER TABLE entidad
    ADD COLUMN nombre_sede VARCHAR(60);

-- Dos perfiles de la misma entidad no pueden llamarse igual (sin distinguir mayúsculas).
CREATE UNIQUE INDEX uq_perfil_nombre ON perfil (entidad_id, lower(nombre));

-- Actos propios de cada entidad: los usarán el calendario y las convocatorias. Se crean con los valores
-- iniciales del tipo y la entidad los edita (D-1).
CREATE TABLE tipo_acto (
    id          UUID         NOT NULL,
    entidad_id  UUID         NOT NULL,
    nombre      VARCHAR(100) NOT NULL,
    orden       SMALLINT     NOT NULL DEFAULT 0,
    creado      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_tipo_acto PRIMARY KEY (id),
    CONSTRAINT fk_tipo_acto_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_tipo_acto_nombre CHECK (btrim(nombre) <> '')
);

CREATE UNIQUE INDEX uq_tipo_acto_nombre ON tipo_acto (entidad_id, lower(nombre));

-- Las entidades que ya existen reciben los actos iniciales (los mismos en los dos tipos mientras D-1
-- siga abierta; la lista vive también en CatalogoActos).
INSERT INTO tipo_acto (id, entidad_id, nombre, orden)
SELECT gen_random_uuid(), e.id, a.nombre, a.orden
FROM entidad e
CROSS JOIN (VALUES ('Junta ordinaria', 0),
                   ('Junta extraordinaria', 1),
                   ('Asamblea general', 2),
                   ('Culto', 3),
                   ('Salida procesional', 4),
                   ('Convivencia', 5)) AS a (nombre, orden);
