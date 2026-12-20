-- Estabilización de E8 (reservas).
-- 1) El aviso «recibo por revisar» al cancelar una reserva aprobada cuyo recibo tiene cobros o está en una
--    remesa se guarda en la reserva, para que Tesorería lo encuentre aunque se pierda la respuesta.
-- 2) Huella (SHA-256 en hexadecimal) de las normas del espacio que el hermano aceptó al pedirlo.
-- Columnas nuevas con valor por defecto constante o nulas: no reescriben la tabla.
ALTER TABLE reserva
    ADD COLUMN recibo_por_revisar BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN normas_sha256 CHAR(64);

CREATE INDEX ix_reserva_recibo_por_revisar ON reserva (entidad_id) WHERE recibo_por_revisar;
