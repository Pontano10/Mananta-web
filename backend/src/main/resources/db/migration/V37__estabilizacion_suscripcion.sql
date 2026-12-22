-- Estabilización de la suscripción (E9).

-- Día desde el que cuenta la gracia del impago: el de la primera devolución o, si se anotó tarde, el día en que se
-- abrió el impago (nunca se bloquea sin haber enviado antes el aviso de inicio con su plazo).
ALTER TABLE suscripcion_impago ADD COLUMN gracia_desde DATE;
UPDATE suscripcion_impago
   SET gracia_desde = GREATEST(inicio, (creado AT TIME ZONE 'Europe/Madrid')::date);
ALTER TABLE suscripcion_impago ALTER COLUMN gracia_desde SET NOT NULL;

-- Cambio de estado manual del SuperAdmin (desde la ficha de la entidad) con el impago abierto: el impago ya no deshace
-- ese estado al resolverse. Se borra cuando el impago vuelve a bloquear o suspender.
ALTER TABLE suscripcion_impago ADD COLUMN cambio_manual TIMESTAMPTZ;

-- Planificar la remesa busca las cuotas de un mes de todas las entidades.
CREATE INDEX ix_suscripcion_cuota_mes ON suscripcion_cuota (mes);
