-- Marca de Mananta en las pantallas de auth-server (inicio y cierre de sesión), solo para desarrollo.
-- La lee de config/auth-server/mananta.json y la aplica en cada arranque: la siembra de auth-server
-- solo carga una parte (sin paleta ni pie) y solo al crear la base. Repetirla no cambia nada más.
-- En producción la marca viaja al importar mananta.json desde el portal de auth-server.
\set ON_ERROR_STOP on
\set documento `cat /config/auth-server/mananta.json`
WITH marca AS (
  SELECT app ->> 'code' AS code, app -> 'branding' AS b
  FROM jsonb_array_elements((:'documento')::jsonb -> 'apps') AS app
)
UPDATE oidc_app a
SET branding_title = m.b ->> 'title',
    branding_color = m.b ->> 'color',
    branding_message = m.b ->> 'message',
    branding_logo = m.b ->> 'logo',
    branding_lang = m.b ->> 'lang',
    branding_title_es = m.b #>> '{texts,es,title}',
    branding_message_es = m.b #>> '{texts,es,message}',
    branding_title_en = m.b #>> '{texts,en,title}',
    branding_message_en = m.b #>> '{texts,en,message}',
    branding_palette = (m.b -> 'palette')::text,
    branding_footer = m.b ->> 'footer'
FROM marca m
WHERE a.code = m.code
RETURNING a.code AS marca_aplicada;
