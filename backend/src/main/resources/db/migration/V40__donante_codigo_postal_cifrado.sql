-- Estabilización de E10: el código postal del donante se cifra, como el del hermano. Se guarda aparte la provincia
-- (las 2 primeras cifras), que es lo que pide el modelo 182. La columna en claro queda vacía: los donantes antiguos se
-- cifran al arrancar la aplicación (DonantesService.cifrarCodigosPostalesAntiguos) y una migración posterior la quitará.

ALTER TABLE donante
    ADD COLUMN codigo_postal_cifrado TEXT,
    ADD COLUMN provincia             VARCHAR(2),
    ADD CONSTRAINT ck_donante_provincia CHECK (provincia IS NULL OR provincia ~ '^[0-9]{2}$');

UPDATE donante SET provincia = left(codigo_postal, 2) WHERE codigo_postal IS NOT NULL;

COMMENT ON COLUMN donante.codigo_postal IS 'Obsoleta (V40): siempre NULL tras arrancar; usar codigo_postal_cifrado.';
