-- Estabilización de la tesorería (E6) antes del primer cobro real. Solo añade.

-- Cuándo se descargó por primera vez el fichero o la relación de la remesa: anularla después exige confirmar que
-- el banco no la ha cobrado (si no, la remesa siguiente volvería a cargar los mismos recibos).
ALTER TABLE remesa ADD COLUMN descargada TIMESTAMPTZ;

-- Desde cuándo el recibo tiene una devolución sin resolver. Se mantiene aunque se cobre en ventanilla: si ese cobro
-- se anula, el recibo vuelve a DEVUELTO (no a PENDIENTE) y no entra solo en la remesa siguiente. Se limpia al volver
-- a remesar o al anular el recibo.
ALTER TABLE recibo ADD COLUMN devuelto_desde TIMESTAMPTZ;
UPDATE recibo SET devuelto_desde = now() WHERE estado = 'DEVUELTO';

-- Defensa en profundidad: el pagador y el mandato de cada cargo son de la misma entidad que la remesa.
ALTER TABLE mandato_sepa ADD CONSTRAINT uq_mandato_sepa_entidad_id UNIQUE (entidad_id, id);
ALTER TABLE remesa_adeudo ADD CONSTRAINT fk_remesa_adeudo_pagador
    FOREIGN KEY (entidad_id, pagador_id) REFERENCES hermano (entidad_id, id);
ALTER TABLE remesa_adeudo ADD CONSTRAINT fk_remesa_adeudo_mandato
    FOREIGN KEY (entidad_id, mandato_id) REFERENCES mandato_sepa (entidad_id, id);

-- Recibos de un hermano (ficha, portal): el índice único de ordinarias es parcial y no sirve para esto.
CREATE INDEX ix_recibo_hermano ON recibo (entidad_id, hermano_id);

-- El banco puede rechazar cargos antes del cargo (remesa aún generada, que luego se carga o se anula): las
-- devoluciones ya no son exclusivas de las remesas cargadas.
ALTER TABLE remesa DROP CONSTRAINT ck_remesa_devueltos;
ALTER TABLE remesa ADD CONSTRAINT ck_remesa_devueltos CHECK (devueltos >= 0 AND devueltos <= adeudos
    AND importe_devuelto >= 0 AND importe_devuelto <= total);
