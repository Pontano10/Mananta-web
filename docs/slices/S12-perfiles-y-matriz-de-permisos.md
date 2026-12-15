# S12 · Perfiles y matriz de permisos

**Épica:** E2 · **Depende de:** S08, S11 · **Estado:** pendiente

## Objetivo
Que cada entidad decida qué ve y qué edita cada perfil (base, cargo o personalizado) sin tocar código,
y que los permisos efectivos de una persona sean la suma de los de sus perfiles.

## Leer antes
ADR-0004 · ESPECIFICACION §3 · fichas S10 y S11 · `MembresiaService.permisosEfectivos`,
`CatalogoPerfiles.permisosFijos`, `InterceptorPermisos`.

## Alcance
- Incluye:
  - Módulos de la matriz (enum `Modulo`): Configuración, Accesos, Censo, Tablón, Calendario,
    Documentos, Secretaría, Tesorería, Reservas, Donativos y Facturación.
  - Tabla `permiso_perfil` (perfil × módulo × `VER | EDITAR`; sin fila = `NINGUNO`).
  - Permisos efectivos = permisos fijos ∪ máximo de la matriz entre los perfiles de la membresía.
    Se calculan en cada petición (ya es así), por lo que un cambio se aplica en la siguiente petición
    sin caché que invalidar.
  - Permisos fijos del Administrador: `EDITAR` en Configuración y Accesos, no modificables. El resto de
    su fila se configura (por defecto, `EDITAR` en todo).
  - Valores iniciales de los perfiles base (al crear la entidad y, por migración, en las existentes):
    | Perfil | EDITAR | VER |
    |---|---|---|
    | Administrador | todo | — |
    | Presidencia / Cofrade Mayor | — | todos menos Accesos |
    | Tesorería | Tesorería, Donativos, Facturación | Censo, Tablón, Calendario, Documentos |
    | Secretaría | Censo, Secretaría, Tablón, Calendario, Documentos | Reservas |
    | Hermano | — | — (el portal no depende de la matriz) |
    Cargos y perfiles personalizados empiezan sin permisos.
  - Perfiles personalizados: crear, renombrar y borrar como los cargos (`409 en_uso` si alguien lo tiene).
  - API (todas con `ACCESOS:VER` para leer y `ACCESOS:EDITAR` para cambiar):
    - `GET /api/entidad/permisos` → módulos, perfiles y matriz (con las casillas fijas marcadas).
    - `PUT /api/entidad/permisos/{perfilId}` → fila completa del perfil (`{modulo: nivel}`); `422` si
      intenta bajar un permiso fijo; `404` si el perfil es de otra entidad.
    - `GET|POST /api/entidad/perfiles-personalizados`, `PUT|DELETE …/{id}`.
  - Auditoría de cada cambio de la matriz (antes y después de la fila).
  - Pantalla «Permisos» en Gestión: tabla perfil × módulo con un selector por casilla (Ninguno / Ver /
    Editar), guardado por perfil, casillas fijas bloqueadas con explicación, módulos opcionales
    desactivados atenuados (su permiso se guarda y se aplica al activarlos). En móvil, una tarjeta por
    perfil. Alta, renombrado y borrado de perfiles personalizados. Textos en `es.json`.
  - El menú muestra cada módulo solo si la persona tiene al menos `VER` (los módulos aún sin pantalla
    siguen como «en preparación»).
- No incluye: asignar perfiles a personas y retirar accesos (S13); declarar el permiso de todos los
  endpoints, prueba de arquitectura y guardas de ruta (S14).

## Diseño
- Migración `V11__matriz_permisos.sql`: `permiso_perfil (id, entidad_id, perfil_id, modulo, nivel,
  creado, actualizado)`, `UNIQUE (perfil_id, modulo)`, FK a perfil con borrado en cascada, CHECK de
  módulo y nivel, índice por `entidad_id`; datos iniciales para los perfiles base existentes.
- `PermisoPerfil extends EntidadScoped`; `MatrizPermisosService` en `acceso`.
- Errores: `404 no_encontrado`, `409 en_uso`, `409 nombre_repetido`, `422 campo_invalido`
  (módulo o nivel desconocido, permiso fijo).

## Pruebas obligatorias
- Migración con PostgreSQL 18 (Testcontainers) y valores iniciales en una entidad existente.
- Suma de perfiles: VER + EDITAR = EDITAR; NINGUNO + VER = VER.
- Un cargo con `TESORERIA:VER` ve Tesorería y recibe `403` al modificarla (controlador de prueba).
- Sin `ACCESOS:EDITAR` no se cambia la matriz (403); sin `ACCESOS:VER` no se lee.
- Acceso cruzado: el Administrador de A no lee ni cambia la fila de un perfil de B adivinando su id (404).
- El permiso fijo del Administrador no se puede quitar.
- Frontend: servicio y componente de la matriz; e2e del flujo de la pantalla.

## Amenazas (STRIDE breve)
- **Elevación:** cambiar la fila de un perfil de otra entidad → búsqueda filtrada por entidad (404).
  Dejarse sin administración → casillas fijas del Administrador.
- **Repudio:** cambios auditados con usuario, perfil y fila anterior/nueva.
- **Manipulación:** el nivel y el módulo se validan contra los enums; el perfil sale del id en la
  entidad activa de la sesión, nunca de un parámetro de entidad.

## Hecho cuando
El Administrador crea un cargo, le da `VER` en Tesorería y quien lo tiene ve Tesorería sin poder
modificarla (probado con una membresía creada en la prueba, porque asignar perfiles llega en S13).
