# S06 · Auditoría, cifrado y errores

**Épica:** E0 · **Depende de:** S05 · **Estado:** pendiente

## Objetivo
Tener las piezas de seguridad y RGPD que usarán todos los módulos: registrar quién hace qué, guardar
cifrados los datos sensibles y responder errores de forma coherente.

## Leer antes
ARQUITECTURA §7 · ADR-0006 · ESPECIFICACION §10.

## Alcance
- Incluye:
  - Migración `auditoria` (`id`, `instante`, `usuario_id`, `entidad_id` nulo, `accion`, `recurso`,
    `recurso_id`, `resultado`, `ip`, `detalle` JSON sin datos personales), con índices por entidad y
    fecha. Solo inserción (sin UPDATE ni DELETE desde la aplicación).
  - `Auditor.registrar(accion, recurso, id, detalle)` que toma usuario, entidad e IP del contexto;
    eventos de login, logout, cambio de entidad y accesos denegados por acceso cruzado.
  - `CampoCifrado` (conversor JPA): AES-256-GCM, IV aleatorio por valor, formato
    `v{version}:{iv}:{cifrado}`, claves por entorno (`MANANTA_CLAVES_CIFRADO` con varias versiones y
    una activa). Re-cifrado perezoso al guardar con la clave activa.
  - `HuellaBusqueda`: HMAC-SHA256 con clave propia para buscar por DNI normalizado sin descifrar.
  - Catálogo de códigos de error (`CodigoError` enum) y documentación en OpenAPI; validaciones de
    Jakarta → `422` con los campos erróneos.
  - Logs JSON (Logback) con identificador de petición; filtro que impide registrar cabeceras
    `Cookie`/`Authorization` y cuerpos.
- No incluye: pantalla de consulta de auditoría (se añadirá para el SuperAdmin y el Administrador en
  una épica posterior).

## Pruebas obligatorias
- El valor cifrado en BD no contiene el texto en claro; se lee bien con la aplicación.
- Rotación: datos con la clave v1 se leen tras activar la v2 y se re-cifran al guardarse.
- Dos valores iguales producen cifrados distintos y la misma huella de búsqueda.
- La aplicación no puede modificar ni borrar filas de `auditoria` (permisos del usuario de BD en
  producción y prueba de repositorio sin métodos de borrado).
- Un error de validación devuelve `422` con `error` y la lista de campos.

## Amenazas (STRIDE breve)
- Divulgación: copia de seguridad robada → datos sensibles cifrados; claves fuera de la BD.
- Repudio: acciones sensibles sin rastro → `Auditor` obligatorio en los servicios de escritura de
  datos personales y dinero (lo vigila la revisión de cada *slice*).

## Hecho cuando
- Las pruebas anteriores pasan y `docs/ARQUITECTURA.md` explica cómo rotar la clave.
