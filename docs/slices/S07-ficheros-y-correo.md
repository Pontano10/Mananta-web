# S07 · Ficheros y correo

**Épica:** E0 · **Depende de:** S05 · **Estado:** pendiente

## Objetivo
Dar a todos los módulos una forma segura de guardar ficheros y de enviar correos, que funcione igual en
el VPS y en AWS.

## Leer antes
ARQUITECTURA §6 · ADR-0005 · `Pontano10/sendmail`: `README.md` (starter Boot 4) y `docs/`.

## Alcance
- Incluye:
  - **Ficheros:** interfaz `Almacen` (`guardar`, `abrir`, `borrar`, `urlTemporal`) con implementación
    S3 (AWS SDK v2, compatible con SeaweedFS). Tabla `fichero` (`EntidadScoped`: `id`, `modulo`, `clave`,
    `nombre_original`, `tipo_mime`, `tamano`, `sha256`, `subido_por`, `creado`). Validación de tamaño
    máximo por módulo y del tipo real (firma del fichero, no solo la extensión). Descarga a través
    del backend con `Content-Disposition: attachment` y comprobación de permisos.
  - **Correo:** `sendmail-spring-boot4-starter` desde Maven Central; `ServicioCorreo.encolar(...)`
    escribe en la tabla `correo_saliente` (outbox: destinatario, asunto, cuerpo HTML y texto,
    adjuntos por referencia a `fichero`, estado, intentos, próximo intento, error). Tarea programada
    con ShedLock que envía por lotes, con reintentos y espera exponencial. Plantillas HTML con el
    logotipo y los colores de la entidad, y versión de texto.
  - Remitente: `"<Nombre de la entidad> vía Mananta" <no-reply@dominio>` y `Reply-To` de la entidad
    si lo tiene configurado.
  - Configuración de SMTP y S3 por variables de entorno.
- No incluye: enlaces seguros de envío de documentos (S26).

## Pruebas obligatorias
- Subida y descarga con SeaweedFS en Testcontainers; un fichero de la entidad A no se descarga desde B
  (`404`).
- Un ejecutable renombrado a `.pdf` se rechaza.
- Un correo encolado llega a un SMTP de pruebas (GreenMail o Mailpit en Testcontainers).
- Fallo SMTP → reintento posterior sin duplicar; tras el máximo de intentos queda `FALLIDO`.
- Dos instancias de la tarea no envían el mismo correo dos veces (ShedLock).

## Amenazas (STRIDE breve)
- Divulgación: ficheros accesibles sin permiso → sin URL públicas; URL temporales de vida corta.
- Manipulación: subida de contenido activo (HTML, SVG con script) → lista de tipos permitidos y
  descarga como adjunto.
- Denegación: ficheros enormes o envíos masivos → límites por fichero y lotes con ritmo controlado.

## Hecho cuando
- Las pruebas anteriores pasan y en el entorno de desarrollo un correo de prueba se ve en Mailpit con
  la marca de la entidad.
