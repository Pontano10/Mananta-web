# S40 · Impago y suspensión

**Épica:** E9 · **Depende de:** S39 (cuotas mensuales y devoluciones) · **Estado:** hecho

## Objetivo
Que una entidad que no paga su cuota de Mananta lo sepa a tiempo y, si no lo arregla, pase sola a **solo
lectura** tras un periodo de gracia. La **suspensión total** la decide siempre el SuperAdmin. Cuando la deuda
queda resuelta, la entidad **se reactiva sola**. Los datos **nunca** se borran.

## Leer antes
Backlog S40 · ficha S39 (`suscripcion_cuota`, devoluciones, acciones de cuota) · ficha S08 (estados de la
entidad: `SOLO_LECTURA` rechaza escrituras con `409 entidad_solo_lectura`; `SUSPENDIDA` impide entrar).

## Decisiones ya tomadas (hilo de S39, 2026-12-22)
- Avisos al Administrador; periodo de gracia configurable por el SuperAdmin; después, `SOLO_LECTURA`.
- La suspensión total solo la decide el SuperAdmin. La entidad se reactiva al pagar. Nunca se borran datos.

## Alcance
- Incluye:
  - **Qué es un impago:** la entidad tiene alguna cuota **devuelta por el banco** que sigue sin cobrar: en
    `DEVUELTA`, o vuelta a `PENDIENTE`/`REMESADA` para cobrarla otra vez. El impago empieza el día de la
    **primera devolución** sin resolver. Queda **resuelto** cuando todas esas cuotas están `COBRADA` (remesa
    cargada o transferencia) o `ANULADA` por el SuperAdmin.
  - **Configuración** (pestaña «Cobros», SuperAdmin): días de gracia (por defecto **30**, de 1 a 180) y cada
    cuántos días se repite el aviso (por defecto **7**, de 0 a 30; 0 = sin recordatorios).
  - **Revisión automática** cada hora (y al momento tras devolver, cargar una remesa o resolver una cuota):
    1. Impago nuevo → se abre (uno abierto por entidad) y se avisa por correo a los **Administradores** de la
       entidad: importe, cuotas, y fecha en que pasará a solo lectura si no paga.
    2. Recordatorio cada N días mientras siga abierto y la entidad no esté suspendida.
    3. Al cumplirse la gracia, si la entidad está `ACTIVA` pasa a **`SOLO_LECTURA`** (motivo «Impago de la cuota
       de Mananta», en la auditoría como cambio automático) y se avisa. Solo se hace **una vez por impago**: si el
       SuperAdmin la reactiva a mano, la revisión no la vuelve a bloquear.
    4. Deuda resuelta → se cierra el impago. Si el bloqueo lo puso el impago (solo lectura automática o
       suspensión desde el panel de impagos) y la entidad sigue así, **vuelve a `ACTIVA`** y se avisa.
  - **Panel «Impagos»** (pestaña «Cobros»): entidades con impago abierto, desde cuándo, días, cuotas, importe,
    estado de la entidad y fecha prevista de solo lectura. Acción **Suspender** (con motivo y confirmación).
  - **La entidad ve** en Configuración → Suscripción (`CONFIGURACION:VER`) un aviso con la deuda y la fecha de
    solo lectura (o desde cuándo lo está).
  - **Auditoría:** `suscripcion_impago.abrir|aviso|solo_lectura|suspender|resolver` y `entidad.cambiar_estado`.
- No incluye: borrar datos (nunca); recargos o intereses; impagos sin devolución (cuotas que no se pudieron
  remesar por falta de mandato: eso lo gestiona el SuperAdmin a mano); avisos en el portal del hermano.

## Diseño
**Migración `V36__impagos.sql`:** `suscripcion_configuracion` + `impago_dias_gracia`, `impago_dias_aviso`;
`suscripcion_cuota` + `devuelta_el DATE` (se rellena con la fecha de la primera devolución, también para las ya
devueltas); tabla `suscripcion_impago (id, entidad_id, inicio, estado ABIERTO/RESUELTO, avisos, ultimo_aviso,
solo_lectura TIMESTAMPTZ, bloqueo_automatico, suspendida TIMESTAMPTZ, suspension_motivo, resuelto, reactivada,
creado)` con único parcial `(entidad_id) WHERE estado = 'ABIERTO'`.

**Backend** (`suscripcion`): `ImpagosService` (revisar todas/una, listar, suspender, configuración, vista de la
entidad) y `RevisionImpagos` (tarea programada con ShedLock). `MembresiaService.administradores()` da los
destinatarios. Plantilla de correo `impago` con cinco variantes.

**API:**
| Método y ruta | Qué hace | Errores |
|---|---|---|
| `GET/PUT /api/plataforma/impagos/configuracion` | Días de gracia y de aviso (SuperAdmin) | 422 |
| `GET /api/plataforma/impagos` | Impagos abiertos (SuperAdmin) | |
| `POST /api/plataforma/impagos/{id}/suspension` `{motivo}` | Suspender (SuperAdmin) | 404, 409 `impago_no_abierto`, `entidad_ya_suspendida` |
| `GET /api/entidad/suscripcion` (`CONFIGURACION:VER`) | Añade `impago` de la entidad activa | |

## Pruebas obligatorias
- Sin `superadmin` → 403 en `/api/plataforma/impagos/**` (y matriz automática de S14).
- La entidad A ve su impago y nunca el de B; sin `CONFIGURACION:VER` → 403.
- Devolución → impago abierto y correo a los Administradores (no a otros perfiles); repetir la revisión no duplica.
- Recordatorio a los N días; 0 los apaga.
- Gracia cumplida → `SOLO_LECTURA` (escribir da 409); reactivada a mano no se vuelve a bloquear.
- Cobro o anulación de las cuotas → impago resuelto y entidad `ACTIVA`; suspendida desde el panel → `ACTIVA` al
  pagar; bloqueada a mano antes del impago → se queda como estaba.
- Migración con PostgreSQL 18. Frontend: specs del panel de impagos y del aviso en Configuración.

## Amenazas (STRIDE breve)
- **Elevación:** `/api/plataforma/**` con `@SoloSuperAdmin`; la vista de la entidad, por la sesión y sin id.
- **Revelación:** el correo va solo a los Administradores de esa entidad; sin IBAN.
- **Manipulación:** los estados los decide el servidor; la tarea bloquea la fila del impago.
- **Repudio:** cada paso queda en la auditoría.
- **Denegación:** una revisión que falla en una entidad no para las demás.

## Decisiones por defecto (confirmadas por el responsable el 2026-12-22)
1. Impago = cuota devuelta sin resolver; empieza en la primera devolución. Sin mandato no hay impago automático.
2. Gracia 30 días y recordatorio cada 7 días (los cambia el SuperAdmin).
3. Avisos solo a los Administradores, por correo y en Configuración → Suscripción.
4. Al pagar se reactiva sola si el bloqueo vino del impago (también la suspensión hecha desde el panel); los
   cambios de estado manuales fuera del panel no se deshacen solos.
5. Solo lectura una vez por impago: si el SuperAdmin la reactiva a mano, se respeta.

## Hecho cuando
- Una cuota devuelta abre el impago y avisa; a los 30 días la entidad queda en solo lectura; al cobrarla, la
  entidad vuelve a estar activa sola; el SuperAdmin puede suspenderla desde el panel.
