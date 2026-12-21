# S38 · Planes y periodo de prueba

**Épica:** E9 · **Depende de:** S08 · **Estado:** hecho

## Objetivo
Que el SuperAdmin defina cuánto paga cada entidad al mes según su número de hermanos activos, que cada
entidad tenga un plan y vea su cuota, y que el periodo de prueba termine solo, sin tocar nada a mano.

## Leer antes
ESPECIFICACION §4 (estados de entidad, planes) · PREGUNTAS_2 §B.3–B.5 · S08 (alta y estados) · ARQUITECTURA §2
(módulos) y §3 (rol `superadmin`).

## Alcance
- Incluye:
  - **Planes** (catálogo de la plataforma): nombre único, descripción opcional y **tramos** por número de
    hermanos activos («hasta N hermanos → X € al mes»; el último tramo, sin límite). Entre 1 y 20 tramos.
  - **Configuración de la suscripción:** días de prueba por defecto (30, de 1 a 365) y **plan por defecto**
    para las altas nuevas.
  - **Plan de cada entidad:** se asigna el plan por defecto al darla de alta (si hay) y el SuperAdmin lo
    cambia desde la ficha. Sin plan, la cuota sale como «sin plan».
  - **Cálculo de la cuota mensual** al momento: hermanos activos del censo → tramo → importe. Se muestra en la
    ficha de la entidad y en un resumen de todas las entidades con el total mensual previsto.
  - **Paso automático de `PRUEBA` a `ACTIVA`** al día siguiente del fin de la prueba (tarea cada hora con
    ShedLock, idempotente), con motivo «Fin del periodo de prueba» en la auditoría. Se guarda la fecha
    **activa desde** (también al activarla a mano), que S39 usará para saber desde qué mes cobrar.
  - **«Suscripción» en la configuración de la entidad** (solo lectura, `CONFIGURACION:VER`): estado, fin de la
    prueba, plan, tramos, hermanos activos y cuota mensual.
- No incluye: cobro por remesa y mandato de la entidad (S39), avisos de impago y suspensión automática (S40),
  facturas (fuera de la aplicación), prorrateo de meses parciales, precios por módulos.

## Diseño

**Migración `V34__planes_y_suscripcion.sql`** (tablas de plataforma del módulo `suscripcion`, con `JdbcClient`):
- `plan (id, nombre UNIQUE lower, descripcion, creado, actualizado)`.
- `plan_tramo (plan_id, orden, hasta_hermanos NULL = sin límite, importe NUMERIC(12,2) ≥ 0)`, PK `(plan_id, orden)`.
- `suscripcion_configuracion (id = 1, dias_prueba 1–365 = 30, plan_defecto_id NULL)`, fila única.
- `suscripcion_entidad (entidad_id PK, plan_id NULL, activa_desde DATE NULL, actualizado)`. Las entidades que ya
  existen y no están en prueba quedan con `activa_desde` = fecha de la migración.

**API** (todas `@SoloSuperAdmin` salvo la última; errores `ProblemDetail`):
| Método y ruta | Qué hace | Errores |
|---|---|---|
| `GET /api/plataforma/planes` | Planes con sus tramos y cuántas entidades lo usan | |
| `POST /api/plataforma/planes` · `PUT …/{id}` | Crear o modificar (afecta al cálculo desde ese momento) | 422 validación, 409 `conflicto` (nombre repetido), 404 |
| `DELETE /api/plataforma/planes/{id}` | Borrar si ninguna entidad lo usa ni es el de por defecto | 409 `en_uso`, 404 |
| `GET/PUT /api/plataforma/suscripcion/configuracion` | Días de prueba y plan por defecto | 422, 404 plan |
| `GET /api/plataforma/suscripciones` | Resumen: entidad, estado, plan, hermanos activos, cuota y total | |
| `GET/PUT /api/plataforma/entidades/{id}/suscripcion` | Ver o cambiar el plan de una entidad | 404 |
| `GET /api/entidad/suscripcion` (`CONFIGURACION:VER`) | La suscripción de la entidad activa | |

Tramos válidos: `hasta` estrictamente creciente y positivo; solo el último sin límite (y es obligatorio que lo
sea, para que todo número de hermanos tenga precio); importes de 0 a 99 999,99 con dos decimales.

**Auditoría:** `plan.crear|modificar|borrar`, `suscripcion.configurar`, `suscripcion.cambiar_plan` (en la
entidad) y `entidad.cambiar_estado` del paso automático (actor sistema).

**Frontend:** `/plataforma/planes` (lista, alta y edición con filas de tramos, borrar con confirmación,
configuración de la prueba), `/plataforma/suscripciones` (resumen) y bloque «Suscripción» en la ficha de la
entidad (plan, hermanos, cuota, cambiar plan). En la gestión, bloque de solo lectura en Configuración.
Pestañas de navegación dentro de Plataforma. Todo en `es.json`.

## Pruebas obligatorias
- Sin `superadmin` → 403 en toda la API de planes, configuración, resumen y suscripción de entidad.
- `GET /api/entidad/suscripcion`: un Administrador de A ve la de A y nunca la de B; un Hermano sin
  `CONFIGURACION:VER` → 403.
- Tramos: cálculo en los límites (0, N, N+1, último sin límite) y validaciones (orden, último sin límite, importes).
- Borrar un plan en uso o por defecto → 409; nombre repetido → 409.
- Alta con plan por defecto y días de prueba configurados.
- Paso automático: `PRUEBA` vencida pasa a `ACTIVA` con auditoría y `activa_desde`; una no vencida, no; relanzar
  no repite. Activar a mano también fija `activa_desde`; volver a `PRUEBA` lo borra.
- Migración con PostgreSQL 18 (Testcontainers).

## Amenazas (STRIDE breve)
- **Elevación:** tocar precios sin ser SuperAdmin → rutas `/api/plataforma/**` solo con rol del token (S08) y
  ArchUnit en los controladores de plataforma.
- **Revelación:** una entidad viendo la cuota de otra → la vista de la entidad sale solo de la sesión, sin id en
  la ruta.
- **Manipulación / repudio:** cambios de precio o de plan sin rastro → auditoría con valores anteriores.
- **Denegación:** dos instancias ejecutando el paso automático → ShedLock y actualización condicional
  (`WHERE estado = 'PRUEBA'`).

## Decisiones por defecto (confirmadas por el responsable el 2026-12-22)
1. Un catálogo de **planes con tramos**; cada entidad tiene uno (el de por defecto al darla de alta).
2. Los importes son lo que se cobra al mes (**IVA incluido**); la factura se hace fuera.
3. La cuota se calcula con los **hermanos activos** del momento; S39 la fijará al generar la remesa.
4. Sin prorrateo. Aquí solo se guarda `activa_desde`; S39 cobrará desde el primer mes que empiece en esa fecha o después.
5. No se crean planes de ejemplo: los precios los pone el SuperAdmin.
6. El plan no se elige en el formulario de alta: se asigna el de por defecto y se cambia en la ficha.

## Hecho cuando
- El SuperAdmin crea un plan con tramos, lo pone por defecto, da de alta una entidad y ve su cuota.
- Una entidad en prueba pasa sola a `ACTIVA` al acabar la prueba.
- El Administrador ve su plan y su cuota en Configuración.
