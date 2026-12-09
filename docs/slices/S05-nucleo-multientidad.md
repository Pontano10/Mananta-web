# S05 · Núcleo multientidad

**Épica:** E0 · **Depende de:** S04 · **Estado:** pendiente

## Objetivo
Garantizar desde el primer módulo que nadie puede ver ni modificar datos de una entidad a la que no
pertenece, y permitir a quien pertenece a varias cambiar entre ellas sin volver a entrar.

## Leer antes
ADR-0003 · ARQUITECTURA §3 («Entidad activa») y §4 · ESPECIFICACION §3.

## Alcance
- Incluye:
  - Migración: `entidad` (`id` UUID, `tipo` `CORPORACION|COFRADIA`, `nombre`, `slug` único,
    `estado`, auditoría de fechas) y `membresia` (`id`, `entidad_id`, `usuario_id`, `hermano_id`
    nulo hasta E3, `estado`, `desde`, `hasta`; única por `(entidad_id, usuario_id)` activa).
  - `EntidadScoped` (`@MappedSuperclass` con `entidad_id` no actualizable) y filtro Hibernate
    `filtroEntidad` activado al inicio de cada petición autenticada con entidad activa.
  - Listener JPA que, al insertar, rellena `entidad_id` desde el contexto y, al actualizar o borrar,
    comprueba que coincide; si no, `AccesoCruzadoException` → `404` y log de seguridad.
  - `ContextoEntidad` (por petición): usuario, entidad activa, permisos (vacíos hasta S12).
    Se construye desde la sesión tras comprobar en BD membresía activa y entidad no `SUSPENDIDA`.
  - `GET /api/yo` amplía con `entidades` (id, nombre, tipo) y `entidadActiva`.
  - `PUT /api/yo/entidad-activa` `{entidadId}`: cambia la entidad activa si hay membresía; si no,
    `404`. Rota el identificador de sesión.
  - Si el usuario tiene una sola entidad, se activa sola; con varias y ninguna activa, el frontend
    muestra el selector.
  - **Kit de pruebas de acceso cruzado**: `PruebaAccesoCruzado` con dos entidades, un usuario en cada
    una y utilidades para comprobar en una línea que un endpoint por ID devuelve `404` desde la otra
    entidad (GET, PUT, PATCH, DELETE) y que los listados no incluyen datos ajenos.
  - Recurso de ejemplo `nota` (solo en el perfil `test`) para validar el kit.
  - Regla ArchUnit: toda `@Entity` en paquetes de negocio extiende `EntidadScoped`, salvo la lista
    blanca de plataforma (`entidad`, `usuario`, `membresia`, `plan`…).
  - Frontend: selector de entidad en la barra superior y pantalla de elección tras el login.
- No incluye: alta de entidades por pantalla (S08); para las pruebas, *fixtures*.

## Pruebas obligatorias
- Kit de acceso cruzado aplicado al recurso de ejemplo: lectura, listado, modificación y borrado.
- Insertar con `entidad_id` de otra entidad (forzado) → error.
- Cambio de entidad sin membresía → `404`; con membresía → nuevo contexto en la siguiente petición.
- Entidad `SUSPENDIDA` → la petición se rechaza con `403 entidad_suspendida`.
- Una consulta JPQL sin filtro activo (por ejemplo, desde una tarea programada) no devuelve nada salvo
  que el código lo pida explícitamente con `ContextoEntidad.ejecutarComoPlataforma(...)`, que queda
  registrado.

## Amenazas (STRIDE breve)
- Elevación / divulgación entre entidades (amenaza principal): filtro común, verificación al escribir,
  `404` uniforme y pruebas obligatorias.
- Manipulación: `entidadId` enviado por el navegador → solo se acepta en el cambio de entidad, y se
  valida contra las membresías.

## Hecho cuando
- Las pruebas del kit pasan y la regla ArchUnit rompe la build si una entidad nueva no extiende
  `EntidadScoped`.
- Un usuario con dos entidades cambia de una a otra desde la interfaz.
