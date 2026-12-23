-- Protección de datos (S44). Supresión de la ficha de un hermano de baja: se borra lo que no hay que conservar y se
-- bloquea el resto hasta `conservar_hasta` (LOPDGDD art. 32); después, una tarea lo anonimiza. Las remesas pierden
-- su fichero y la copia del IBAN de sus adeudos a los 14 meses de la fecha de cobro.
ALTER TABLE hermano ADD COLUMN suprimido_el TIMESTAMPTZ;
ALTER TABLE hermano ADD COLUMN conservar_hasta DATE;
ALTER TABLE hermano ADD COLUMN anonimizado_el TIMESTAMPTZ;
ALTER TABLE hermano ADD CONSTRAINT ck_hermano_supresion CHECK (
    (suprimido_el IS NULL AND conservar_hasta IS NULL AND anonimizado_el IS NULL)
    OR (suprimido_el IS NOT NULL AND conservar_hasta IS NOT NULL AND estado = 'BAJA'));
-- Fichas bloqueadas pendientes de anonimizar, para la tarea diaria.
CREATE INDEX ix_hermano_conservar_hasta ON hermano (conservar_hasta)
    WHERE suprimido_el IS NOT NULL AND anonimizado_el IS NULL;

ALTER TABLE remesa ADD COLUMN datos_purgados_el TIMESTAMPTZ;
-- Una remesa por fichero guarda su XML hasta la purga; la huella se queda siempre.
ALTER TABLE remesa DROP CONSTRAINT ck_remesa_xml;
ALTER TABLE remesa ADD CONSTRAINT ck_remesa_xml CHECK (
    (forma_envio = 'FICHERO_SEPA') = (xml_huella IS NOT NULL)
    AND (forma_envio = 'FICHERO_SEPA' OR xml_cifrado IS NULL)
    AND (forma_envio <> 'FICHERO_SEPA' OR xml_cifrado IS NOT NULL OR datos_purgados_el IS NOT NULL));
ALTER TABLE remesa_adeudo ALTER COLUMN iban_cifrado DROP NOT NULL;
CREATE INDEX ix_remesa_purga ON remesa (fecha_cobro) WHERE datos_purgados_el IS NULL;
