-- S33: libro de ingresos y gastos. Cuentas de tesorería (caja y bancos), categorías de movimiento, ejercicios
-- contables con cierre inmutable y movimientos (manuales, traspasos y apuntes automáticos de los cobros).
-- Preparado para partida doble: cada cuenta y categoría puede llevar su código del PGC de ESFL y cada movimiento
-- podrá descomponerse en apuntes sin cambiar su origen.

-- Ejercicios contables. Se crean al usarse, con las fechas del inicio de ejercicio de la entidad en ese momento.
CREATE TABLE ejercicio_contable (
    entidad_id   UUID          NOT NULL,
    ejercicio    INTEGER       NOT NULL,
    inicio       DATE          NOT NULL,
    fin          DATE          NOT NULL,
    estado       VARCHAR(10)   NOT NULL DEFAULT 'ABIERTO',
    cerrado      TIMESTAMPTZ,
    cerrado_por  UUID,
    ingresos     NUMERIC(12,2),
    gastos       NUMERIC(12,2),
    CONSTRAINT pk_ejercicio_contable PRIMARY KEY (entidad_id, ejercicio),
    CONSTRAINT fk_ejercicio_contable_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_ejercicio_contable_cerrado_por FOREIGN KEY (cerrado_por) REFERENCES usuario (id),
    CONSTRAINT ck_ejercicio_contable_estado CHECK (estado IN ('ABIERTO', 'CERRADO')),
    CONSTRAINT ck_ejercicio_contable_fechas CHECK (fin > inicio),
    CONSTRAINT ck_ejercicio_contable_cierre CHECK ((estado = 'ABIERTO' AND cerrado IS NULL)
        OR (estado = 'CERRADO' AND cerrado IS NOT NULL AND ingresos IS NOT NULL AND gastos IS NOT NULL))
);

-- Cuentas de tesorería. uso = EFECTIVO (cobros en efectivo) o BANCO (transferencias y remesas): una de cada como
-- mucho por entidad. El saldo de apertura es el de la cuenta al empezar su ejercicio de apertura.
CREATE TABLE cuenta_tesoreria (
    id                  UUID          NOT NULL,
    entidad_id          UUID          NOT NULL,
    tipo                VARCHAR(10)   NOT NULL,
    nombre              VARCHAR(80)   NOT NULL,
    iban_cifrado        TEXT,
    iban_final          VARCHAR(4),
    uso                 VARCHAR(10),
    codigo_pgc          VARCHAR(10),
    saldo_apertura      NUMERIC(12,2) NOT NULL DEFAULT 0,
    ejercicio_apertura  INTEGER       NOT NULL,
    archivada           BOOLEAN       NOT NULL DEFAULT false,
    orden               INTEGER       NOT NULL DEFAULT 0,
    version             BIGINT        NOT NULL DEFAULT 0,
    creado              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_cuenta_tesoreria PRIMARY KEY (id),
    CONSTRAINT uq_cuenta_tesoreria_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_cuenta_tesoreria_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_cuenta_tesoreria_tipo CHECK (tipo IN ('CAJA', 'BANCO')),
    CONSTRAINT ck_cuenta_tesoreria_uso CHECK (uso IS NULL OR uso IN ('EFECTIVO', 'BANCO')),
    CONSTRAINT ck_cuenta_tesoreria_uso_activa CHECK (uso IS NULL OR NOT archivada),
    CONSTRAINT ck_cuenta_tesoreria_iban CHECK ((iban_cifrado IS NULL) = (iban_final IS NULL))
);
CREATE UNIQUE INDEX uq_cuenta_tesoreria_nombre ON cuenta_tesoreria (entidad_id, lower(nombre));
CREATE UNIQUE INDEX uq_cuenta_tesoreria_uso ON cuenta_tesoreria (entidad_id, uso) WHERE uso IS NOT NULL;

-- Categorías de ingreso y de gasto. sistema marca las que usan los apuntes automáticos (no se archivan).
CREATE TABLE categoria_movimiento (
    id          UUID          NOT NULL,
    entidad_id  UUID          NOT NULL,
    tipo        VARCHAR(10)   NOT NULL,
    nombre      VARCHAR(80)   NOT NULL,
    codigo_pgc  VARCHAR(10),
    sistema     VARCHAR(30),
    archivada   BOOLEAN       NOT NULL DEFAULT false,
    orden       INTEGER       NOT NULL DEFAULT 0,
    version     BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_categoria_movimiento PRIMARY KEY (id),
    CONSTRAINT uq_categoria_movimiento_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_categoria_movimiento_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT ck_categoria_movimiento_tipo CHECK (tipo IN ('INGRESO', 'GASTO')),
    CONSTRAINT ck_categoria_movimiento_sistema CHECK (sistema IS NULL OR (tipo = 'INGRESO' AND NOT archivada
        AND sistema IN ('CUOTAS_ORDINARIAS', 'CUOTAS_EXTRAORDINARIAS', 'GASTOS_DEVOLUCION')))
);
CREATE UNIQUE INDEX uq_categoria_movimiento_nombre ON categoria_movimiento (entidad_id, tipo, lower(nombre));
CREATE UNIQUE INDEX uq_categoria_movimiento_sistema ON categoria_movimiento (entidad_id, sistema) WHERE sistema IS NOT NULL;

-- Saldos finales por cuenta guardados al cerrar un ejercicio (informativos: cuadran con los movimientos).
CREATE TABLE saldo_ejercicio (
    entidad_id   UUID          NOT NULL,
    ejercicio    INTEGER       NOT NULL,
    cuenta_id    UUID          NOT NULL,
    saldo_final  NUMERIC(12,2) NOT NULL,
    CONSTRAINT pk_saldo_ejercicio PRIMARY KEY (entidad_id, ejercicio, cuenta_id),
    CONSTRAINT fk_saldo_ejercicio_ejercicio FOREIGN KEY (entidad_id, ejercicio)
        REFERENCES ejercicio_contable (entidad_id, ejercicio),
    CONSTRAINT fk_saldo_ejercicio_cuenta FOREIGN KEY (entidad_id, cuenta_id) REFERENCES cuenta_tesoreria (entidad_id, id)
);

-- Movimientos del libro. Los automáticos enlazan con su cobro o remesa; una rectificación (importe negativo)
-- deshace un cobro anulado o devuelto sin tocar el apunte original.
CREATE TABLE movimiento (
    id                 UUID          NOT NULL,
    entidad_id         UUID          NOT NULL,
    ejercicio          INTEGER       NOT NULL,
    fecha              DATE          NOT NULL,
    tipo               VARCHAR(10)   NOT NULL,
    cuenta_id          UUID          NOT NULL,
    cuenta_destino_id  UUID,
    categoria_id       UUID,
    importe            NUMERIC(12,2) NOT NULL,
    concepto           VARCHAR(200)  NOT NULL,
    nota               VARCHAR(500),
    origen             VARCHAR(15)   NOT NULL,
    cobro_id           UUID,
    remesa_id          UUID,
    rectifica_id       UUID,
    creado             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    creado_por         UUID          NOT NULL,
    modificado         TIMESTAMPTZ,
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_movimiento PRIMARY KEY (id),
    CONSTRAINT uq_movimiento_entidad_id UNIQUE (entidad_id, id),
    CONSTRAINT fk_movimiento_ejercicio FOREIGN KEY (entidad_id, ejercicio) REFERENCES ejercicio_contable (entidad_id, ejercicio),
    CONSTRAINT fk_movimiento_cuenta FOREIGN KEY (entidad_id, cuenta_id) REFERENCES cuenta_tesoreria (entidad_id, id),
    CONSTRAINT fk_movimiento_cuenta_destino FOREIGN KEY (entidad_id, cuenta_destino_id) REFERENCES cuenta_tesoreria (entidad_id, id),
    CONSTRAINT fk_movimiento_categoria FOREIGN KEY (entidad_id, categoria_id) REFERENCES categoria_movimiento (entidad_id, id),
    CONSTRAINT fk_movimiento_cobro FOREIGN KEY (entidad_id, cobro_id) REFERENCES cobro (entidad_id, id),
    CONSTRAINT fk_movimiento_remesa FOREIGN KEY (entidad_id, remesa_id) REFERENCES remesa (entidad_id, id),
    CONSTRAINT fk_movimiento_rectifica FOREIGN KEY (entidad_id, rectifica_id) REFERENCES movimiento (entidad_id, id),
    CONSTRAINT fk_movimiento_creado_por FOREIGN KEY (creado_por) REFERENCES usuario (id),
    CONSTRAINT ck_movimiento_tipo CHECK (tipo IN ('INGRESO', 'GASTO', 'TRASPASO')),
    CONSTRAINT ck_movimiento_origen CHECK (origen IN ('MANUAL', 'COBRO', 'REMESA', 'RECTIFICACION')),
    CONSTRAINT ck_movimiento_segun_tipo CHECK (
        (tipo = 'TRASPASO' AND origen = 'MANUAL' AND categoria_id IS NULL AND cuenta_destino_id IS NOT NULL
            AND cuenta_destino_id <> cuenta_id)
        OR (tipo <> 'TRASPASO' AND categoria_id IS NOT NULL AND cuenta_destino_id IS NULL)),
    CONSTRAINT ck_movimiento_importe CHECK ((origen = 'RECTIFICACION' AND importe < 0)
        OR (origen <> 'RECTIFICACION' AND importe > 0)),
    CONSTRAINT ck_movimiento_segun_origen CHECK (
        (origen = 'MANUAL' AND cobro_id IS NULL AND remesa_id IS NULL AND rectifica_id IS NULL)
        OR (origen = 'COBRO' AND tipo = 'INGRESO' AND cobro_id IS NOT NULL AND remesa_id IS NULL AND rectifica_id IS NULL)
        OR (origen = 'REMESA' AND tipo = 'INGRESO' AND remesa_id IS NOT NULL AND cobro_id IS NULL AND rectifica_id IS NULL)
        OR (origen = 'RECTIFICACION' AND tipo = 'INGRESO' AND cobro_id IS NOT NULL AND rectifica_id IS NOT NULL))
);
CREATE INDEX ix_movimiento_entidad_ejercicio_fecha ON movimiento (entidad_id, ejercicio, fecha);
CREATE INDEX ix_movimiento_entidad_cuenta ON movimiento (entidad_id, cuenta_id, ejercicio);
CREATE INDEX ix_movimiento_entidad_destino ON movimiento (entidad_id, cuenta_destino_id, ejercicio)
    WHERE cuenta_destino_id IS NOT NULL;
-- Idempotencia de los apuntes automáticos: un apunte por cobro, uno por remesa y categoría, una rectificación por cobro.
CREATE UNIQUE INDEX uq_movimiento_cobro ON movimiento (entidad_id, cobro_id) WHERE origen = 'COBRO';
CREATE UNIQUE INDEX uq_movimiento_remesa ON movimiento (entidad_id, remesa_id, categoria_id) WHERE origen = 'REMESA';
CREATE UNIQUE INDEX uq_movimiento_rectificacion ON movimiento (entidad_id, cobro_id) WHERE origen = 'RECTIFICACION';

-- Un ejercicio cerrado no vuelve a abrirse ni cambia; tampoco se borra.
CREATE FUNCTION ejercicio_contable_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.estado = 'CERRADO' THEN
        RAISE EXCEPTION 'El ejercicio % está cerrado y no se puede modificar', OLD.ejercicio
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER tg_ejercicio_contable_inmutable BEFORE UPDATE OR DELETE ON ejercicio_contable
    FOR EACH ROW EXECUTE FUNCTION ejercicio_contable_inmutable();

-- Ningún movimiento entra, cambia ni sale de un ejercicio cerrado, y su fecha cae siempre dentro de su ejercicio.
CREATE FUNCTION movimiento_ejercicio_abierto() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    e ejercicio_contable%ROWTYPE;
BEGIN
    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        SELECT * INTO e FROM ejercicio_contable WHERE entidad_id = OLD.entidad_id AND ejercicio = OLD.ejercicio;
        IF e.estado = 'CERRADO' THEN
            RAISE EXCEPTION 'El ejercicio % está cerrado', OLD.ejercicio USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    SELECT * INTO e FROM ejercicio_contable WHERE entidad_id = NEW.entidad_id AND ejercicio = NEW.ejercicio;
    IF e.estado = 'CERRADO' THEN
        RAISE EXCEPTION 'El ejercicio % está cerrado', NEW.ejercicio USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF NEW.fecha < e.inicio OR NEW.fecha > e.fin THEN
        RAISE EXCEPTION 'La fecha % no pertenece al ejercicio %', NEW.fecha, NEW.ejercicio
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER tg_movimiento_ejercicio_abierto BEFORE INSERT OR UPDATE OR DELETE ON movimiento
    FOR EACH ROW EXECUTE FUNCTION movimiento_ejercicio_abierto();

-- Los saldos de cierre solo se escriben al cerrar (con el ejercicio aún abierto en la transacción) y no cambian.
CREATE FUNCTION saldo_ejercicio_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'INSERT' OR EXISTS (SELECT 1 FROM ejercicio_contable c WHERE c.entidad_id = NEW.entidad_id
            AND c.ejercicio = NEW.ejercicio AND c.estado = 'CERRADO') THEN
        RAISE EXCEPTION 'Los saldos de un ejercicio cerrado no se pueden modificar'
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER tg_saldo_ejercicio_inmutable BEFORE INSERT OR UPDATE OR DELETE ON saldo_ejercicio
    FOR EACH ROW EXECUTE FUNCTION saldo_ejercicio_inmutable();

-- El saldo de apertura de una cuenta no cambia si su ejercicio de apertura (el viejo o el nuevo) está cerrado.
CREATE FUNCTION cuenta_tesoreria_apertura() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.saldo_apertura IS DISTINCT FROM OLD.saldo_apertura
            OR NEW.ejercicio_apertura IS DISTINCT FROM OLD.ejercicio_apertura THEN
        IF EXISTS (SELECT 1 FROM ejercicio_contable c WHERE c.entidad_id = NEW.entidad_id AND c.estado = 'CERRADO'
                AND c.ejercicio IN (OLD.ejercicio_apertura, NEW.ejercicio_apertura)) THEN
            RAISE EXCEPTION 'El saldo de apertura pertenece a un ejercicio cerrado'
                USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER tg_cuenta_tesoreria_apertura BEFORE UPDATE ON cuenta_tesoreria
    FOR EACH ROW EXECUTE FUNCTION cuenta_tesoreria_apertura();
CREATE FUNCTION cuenta_tesoreria_sin_borrado() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Una cuenta de tesorería no se borra: se archiva' USING ERRCODE = 'integrity_constraint_violation';
END;
$$;
CREATE TRIGGER tg_cuenta_tesoreria_sin_borrado BEFORE DELETE ON cuenta_tesoreria
    FOR EACH ROW EXECUTE FUNCTION cuenta_tesoreria_sin_borrado();
