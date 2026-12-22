# Estabilización de la suscripción (E9: S38–S40)

**Rama:** `claude/project-thread-yoteoi` sobre `main` · **Migración `V37`** (pequeña) · **Un PR.**

## Estado de partida (2026-12-22)

- Frontend: lint, 472 pruebas (59 ficheros) y build en verde. Aviso conocido del bundle (644 kB > 600 kB).
- Backend: suite completa con PostgreSQL 18 (Testcontainers); el resultado va al PR.
- Revisores de seguridad, técnico y UX sobre `4a649f4..ac778d6`. **Sin acceso cruzado entre entidades ni IDOR**:
  controladores de plataforma con `@SoloSuperAdmin`, la entidad solo lee lo suyo (`CONFIGURACION:VER`, entidad de la
  sesión), IBAN cifrado y enmascarado, XML SEPA escapado y validado contra el XSD, correos sin inyección, el bloqueo de
  `SOLO_LECTURA`/`SUSPENDIDA` se aplica en cada petición (portal incluido), generación con cerrojo y único `(entidad, mes)`.

## Alcance propuesto: lo que se corrige

### A. Cobro e impago (graves y medios)

1. **Meses que se pierden** (grave): la cuota de un mes solo se crea si la entidad entra en la remesa de ese mes. Si
   queda fuera (sin mandato, mandato caducado, cuotas devueltas sin resolver o desmarcada a mano) ese mes no se cobra
   nunca salvo que el SuperAdmin genere luego una remesa de ese mes pasado. Una entidad en impago deja de acumular
   meses. **Propuesta:** al generar, crear la cuota `PENDIENTE` de toda entidad cobrable que quede fuera, para que entre
   en la siguiente remesa (un cargo con todos sus meses) o se marque cobrada por transferencia. Anular sigue siendo «no
   cobrar nunca». Cambia la decisión confirmada de S39 «desmarcar no crea la cuota»: **la decide Víctor.**
2. **Bloqueo sin aviso previo** (grave): si una devolución se anota más de 30 días tarde (la fecha puede ser pasada),
   la entidad pasa a solo lectura en la misma revisión sin haber recibido el aviso de inicio con su plazo. La gracia se
   contará desde el día en que se anota la devolución (nunca antes).
3. **Cambio de estado manual frente a la revisión horaria:** comparten cerrojo y la fila de la entidad se bloquea; la
   revisión ya no puede pisar una suspensión manual hecha a la vez. Si el SuperAdmin cambia el estado a mano con un
   impago abierto, el impago olvida su bloqueo automático: al pagar no se deshace una suspensión manual posterior (p.
   ej. por otro motivo) y no se vuelve a bloquear sola (coherente con «solo lectura una vez por impago»).
4. **Primer mes cobrado:** `activa_desde` = día siguiente al fin de la prueba, no el día en que corre la tarea (si el
   servidor estaba parado el día 1 se retrasaba un mes).
5. **Tope de 1.000 entidades** sin aviso: error claro (`409 demasiadas_entidades`) en vez de cortar en silencio.
6. **Rendimiento dentro del cerrojo global:** lectura en bloque de `activa_desde` y de los mandatos vigentes; IBAN
   descifrado solo para los cargos; los mandatos ya usados se buscan solo entre los vigentes. Índice por `mes` (`V37`).
7. Tras cargar o devolver, si la revisión de impagos falla se dice en la respuesta (antes se tragaba el error); la
   orquestación pasa del controlador a un servicio. El correo de resolución usa la fecha de la revisión.

### B. Privacidad y avisos (menores)

8. Los motivos que escribe el SuperAdmin (anular cuota, cancelar mandato, suspender) se auditan como plataforma, y el
   formulario avisa de que la entidad verá el motivo.
9. El correo de impago lleva el nombre de la entidad en el asunto y el cuerpo.

### C. Interfaz

10. Errores por campo (`mat-error` traducido) en todos los formularios de E9 y validadores en vez de comprobaciones a mano.
11. **Aviso global** de solo lectura, impago o suspensión en la cabecera de gestión, con enlace a Configuración → Suscripción.
12. Fechas en formato `es-ES`; tramos «De 1 a N»; plurales («1 cuota», «1 hermano»); «terminada en 1234» en vez de `****1234`.
13. Confirmaciones con verbo («Sí, anular la remesa», «Sí, suspender») sin doble confirmación; foco al abrir y cerrar
    formularios; avisos junto a la acción; estados de carga y error con reintento; tablas desplazables con teclado;
    motivos de devolución con el texto primero.

### D. Pruebas nuevas

Regresión de cada punto, más la deuda de S39: dos generaciones a la vez (dos hilos), mandato caducado (firma de hace
más de 36 meses), doble carga y doble devolución concurrentes, `SUSPENDIDA` → `ACTIVA` al anular la deuda.

## Fuera de alcance (a `deuda-pruebas.md` o al backlog)

- Reloj inyectable en suscripción (pruebas cerca de fin de mes).
- Conservar en el detalle de la remesa los meses de un cargo devuelto y vuelto a cobrar (hoy se desvinculan).
- Medio de contacto de Mananta en el aviso de impago: falta saber cuál (correo o teléfono de soporte).
- Antes del primer cobro real: datos de acreedor de Mananta en `/plataforma/cobros` y remesa de prueba con el banco (D-4).

## Cómo quedó (2026-12-22)

- Hecho todo lo de A, B, C y D salvo:
  - **Punto 7, error de la revisión en la respuesta:** descartado para no cambiar la respuesta de la API; la revisión
    horaria lo reintenta y el fallo queda en el log. La orquestación sigue en el controlador (menor).
  - **Punto 8:** los motivos siguen auditándose dentro de la entidad (ya los ve en la cuota o el mandato); se añadió
    en los tres formularios el aviso «La entidad verá este motivo».
  - **Punto 11:** el aviso global es el de **solo lectura** (con `estado` de la entidad activa en `/api/yo`); el aviso
    de impago antes del bloqueo sigue solo para los Administradores (correo y Configuración → Suscripción).
  - **Avisos junto a la acción:** el aviso de resultado queda donde estaba, pero recibe el foco y se desplaza a la vista.
- Tramos: el primero dice «Hasta N hermanos» (no «De 1 a N»): una entidad con 0 hermanos activos también paga el
  primer tramo.
- Pruebas nuevas: 4 en `ImpagosIT` (devolución anotada tarde, suspensión manual posterior, reactivar al anular,
  asunto con nombre y plural; más el estado en `/api/yo`), 3 en `CobroEntidadesIT` (desmarcada → pendiente → dos
  meses en un cargo, mandato caducado con su borde, dos generaciones a la vez), `activa_desde` con la tarea atrasada en
  `PlanesYSuscripcionIT`; frontend: confirmaciones en la página (remesa y cuotas), errores por campo, aviso de solo
  lectura en el *shell*; e2e de plataforma actualizado.
