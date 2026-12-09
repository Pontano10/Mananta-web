# ADR-0004 · Perfiles por entidad y matriz de permisos

**Estado:** Aceptada · **Fecha:** 2026-12-09

## Contexto
Cada entidad decide qué ve y qué edita cada cargo (PREGUNTAS.md, preguntas 11, 12 y 14). Una persona
puede tener varios perfiles y pertenecer a varias entidades con perfiles distintos.

## Decisión
- `perfil` por entidad, de tres tipos: `BASE` (Administrador, Presidencia/Cofrade Mayor, Tesorería,
  Secretaría, Hermano), `CARGO` (predefinidos del tipo de entidad, editables) y `PERSONALIZADO`.
- `permiso_perfil`: perfil × módulo × `NINGUNO | VER | EDITAR`. `EDITAR` incluye `VER`.
- Permiso efectivo = el nivel más alto entre los perfiles de la membresía.
- Fijos: el **Administrador** siempre tiene `EDITAR` en Configuración y Accesos; el **Hermano** tiene
  el portal; el **SuperAdmin** es un rol de plataforma, no un perfil de entidad.
- Cada endpoint declara `@RequierePermiso(modulo, nivel)` o `@SoloSuperAdmin`; uno sin declaración
  rompe la build.
- Lo que un hermano ve en el portal (sus datos, sus recibos, lo publicado para él) no depende de la
  matriz, sino de reglas de propiedad del recurso.

## Consecuencias
- Configurable por cada entidad sin tocar código.
- Los permisos efectivos se calculan al cambiar de entidad y se guardan en la sesión; un cambio en la
  matriz invalida los permisos en caché de las sesiones de esa entidad.

## Alternativas descartadas
- **Roles fijos en código:** no cubre los cargos propios de cada entidad.
- **Permisos por acción fina** (crear recibo, anular recibo…): demasiado complejo para los
  administradores; se puede añadir por módulo si hiciera falta.
