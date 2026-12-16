-- Actas de las convocatorias celebradas (S25, ESPECIFICACION §6).

-- `acta`: una por convocatoria. Al aprobarla se numera (correlativo por entidad y año de la reunión), se
-- congela una foto de los datos de la reunión (JSON en texto) y se guarda el PDF definitivo con su huella.
CREATE TABLE acta (
    id                 UUID          NOT NULL,
    entidad_id         UUID          NOT NULL,
    convocatoria_id    UUID          NOT NULL,
    titulo             VARCHAR(200)  NOT NULL,
    cuerpo             TEXT          NOT NULL DEFAULT '',
    incluir_asistentes BOOLEAN       NOT NULL DEFAULT TRUE,
    estado             VARCHAR(20)   NOT NULL DEFAULT 'BORRADOR',
    anio               INTEGER       NOT NULL,
    numero             INTEGER,
    fecha_aprobacion   DATE,
    aprobada_en        VARCHAR(200),
    aprobada_por       UUID,
    aprobada_momento   TIMESTAMPTZ,
    datos_reunion      TEXT,
    pdf_fichero_id     UUID,
    pdf_huella         VARCHAR(64),
    creado_por         UUID          NOT NULL,
    actualizado_por    UUID          NOT NULL,
    creado             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizado        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_acta PRIMARY KEY (id),
    CONSTRAINT uq_acta_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT uq_acta_convocatoria UNIQUE (entidad_id, convocatoria_id),
    CONSTRAINT uq_acta_numero UNIQUE (entidad_id, anio, numero),
    CONSTRAINT fk_acta_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_acta_convocatoria FOREIGN KEY (entidad_id, convocatoria_id)
        REFERENCES convocatoria (entidad_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_acta_pdf FOREIGN KEY (pdf_fichero_id) REFERENCES fichero (id),
    CONSTRAINT fk_acta_aprobada_por FOREIGN KEY (aprobada_por) REFERENCES usuario (id),
    CONSTRAINT fk_acta_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT fk_acta_actualizado_por FOREIGN KEY (actualizado_por) REFERENCES usuario (id),
    CONSTRAINT ck_acta_estado CHECK (estado IN ('BORRADOR', 'APROBADA')),
    CONSTRAINT ck_acta_titulo CHECK (length(btrim(titulo)) > 0),
    CONSTRAINT ck_acta_anio CHECK (anio BETWEEN 2000 AND 2100),
    CONSTRAINT ck_acta_numero CHECK (numero IS NULL OR numero > 0),
    CONSTRAINT ck_acta_cuerpo CHECK (length(cuerpo) <= 200000),
    CONSTRAINT ck_acta_aprobada CHECK ((estado = 'APROBADA') = (numero IS NOT NULL AND fecha_aprobacion IS NOT NULL
        AND aprobada_por IS NOT NULL AND aprobada_momento IS NOT NULL AND datos_reunion IS NOT NULL
        AND pdf_fichero_id IS NOT NULL AND pdf_huella IS NOT NULL))
);

CREATE INDEX ix_acta_libro ON acta (entidad_id, anio DESC, numero DESC);

-- `acta_diligencia`: notas añadidas a un acta aprobada. Tampoco se cambian ni se borran.
CREATE TABLE acta_diligencia (
    id         UUID           NOT NULL,
    entidad_id UUID           NOT NULL,
    acta_id    UUID           NOT NULL,
    texto      VARCHAR(1000)  NOT NULL,
    creado_por UUID           NOT NULL,
    creado     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT pk_acta_diligencia PRIMARY KEY (id),
    CONSTRAINT fk_acta_diligencia_acta FOREIGN KEY (entidad_id, acta_id) REFERENCES acta (entidad_id, id),
    CONSTRAINT fk_acta_diligencia_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT ck_acta_diligencia_texto CHECK (length(btrim(texto)) > 0)
);

CREATE INDEX ix_acta_diligencia_acta ON acta_diligencia (entidad_id, acta_id, creado);

-- Un acta aprobada es inmutable, también por SQL directo. Solo se permite cambiar el PDF guardado (al añadir
-- una diligencia se regenera) y los campos técnicos de control.
CREATE FUNCTION acta_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.estado = 'APROBADA' THEN
        IF TG_OP = 'DELETE' THEN
            RAISE EXCEPTION 'Un acta aprobada no se puede borrar' USING ERRCODE = 'integrity_constraint_violation';
        END IF;
        IF (NEW.entidad_id, NEW.convocatoria_id, NEW.titulo, NEW.cuerpo, NEW.incluir_asistentes, NEW.estado,
            NEW.anio, NEW.numero, NEW.fecha_aprobacion, NEW.aprobada_en, NEW.aprobada_por, NEW.aprobada_momento,
            NEW.datos_reunion, NEW.creado_por, NEW.creado)
           IS DISTINCT FROM
           (OLD.entidad_id, OLD.convocatoria_id, OLD.titulo, OLD.cuerpo, OLD.incluir_asistentes, OLD.estado,
            OLD.anio, OLD.numero, OLD.fecha_aprobacion, OLD.aprobada_en, OLD.aprobada_por, OLD.aprobada_momento,
            OLD.datos_reunion, OLD.creado_por, OLD.creado) THEN
            RAISE EXCEPTION 'Un acta aprobada no se puede modificar' USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER tg_acta_inmutable BEFORE UPDATE OR DELETE ON acta
    FOR EACH ROW EXECUTE FUNCTION acta_inmutable();

CREATE FUNCTION acta_diligencia_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Una diligencia no se puede modificar ni borrar' USING ERRCODE = 'integrity_constraint_violation';
END;
$$;

CREATE TRIGGER tg_acta_diligencia_inmutable BEFORE UPDATE OR DELETE ON acta_diligencia
    FOR EACH ROW EXECUTE FUNCTION acta_diligencia_inmutable();

-- Las diligencias solo se añaden a actas aprobadas.
CREATE FUNCTION acta_diligencia_solo_aprobada() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM acta a WHERE a.id = NEW.acta_id AND a.estado = 'APROBADA') THEN
        RAISE EXCEPTION 'Solo se añaden diligencias a un acta aprobada' USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER tg_acta_diligencia_solo_aprobada BEFORE INSERT ON acta_diligencia
    FOR EACH ROW EXECUTE FUNCTION acta_diligencia_solo_aprobada();
