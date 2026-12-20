# Estabilización de las reservas (E8: S36–S37)

**Rama:** `claude/project-thread-crsqoq` sobre `main` · **Migración `V33`** (pequeña) · **Un PR.**

## Estado de partida (2026-12-20)

- Frontend: lint, 444 pruebas (57 ficheros) y build en verde. Aviso conocido del bundle (644 kB > 600 kB).
- Backend: suite completa con PostgreSQL 18 (Testcontainers); el resultado va al PR.
- Revisores de seguridad, técnico y UX sobre `084a1db..61ae097`. **Sin acceso cruzado entre entidades ni IDOR**
  en el portal: consultas filtradas por `entidad_id`, FK compuestas, mismo 404 para lo ajeno, la ocupación no dice
  quién reserva, endpoints con permiso, correos escapados. **Nunca dos reservas aprobadas solapadas** (exclusión
  GiST, bloqueo por espacio y versión).

## Alcance propuesto: lo que se corrige

### A. Reglas y concurrencia (medios)

1. **Límite de 5 pendientes no atómico**: el bloqueo es por espacio y el límite por hermano; pidiendo a la vez en
   espacios distintos se pasa de 5. Bloqueo por hermano (antes del de espacio) y prueba concurrente.
2. **Límites de 50 espacios y 20 franjas** (pendiente de S36): el bloqueo de la fila `entidad` (tabla de otro
   módulo) pasa a bloqueo consultivo propio; prueba de altas simultáneas.
3. **Aprobar sin volver a validar**: se podía aprobar una reserva con fecha pasada, de un espacio archivado o de un
   hermano dado de baja (y emitirle recibo). Ahora `409` con mensaje claro («recházala»). Las pendientes vencidas
   no cuentan para el límite de 5.
4. **Cambio de hora (marzo/octubre)**: una reserva por horas en la hora que no existe daba `500`; ahora `422`
   con mensaje. El importe por horas sigue siendo por las horas pedidas.
5. **Pedir hoy una hora ya pasada** (antelación mínima 0): se rechaza.
6. **Borrar un espacio o una franja con una solicitud entrando a la vez** daba `500`: mismo bloqueo que
   `solicitar` y `409 en_uso`.
7. **Un nombre de espacio con saltos de línea tumbaba aprobar, rechazar y cancelar** (el asunto del correo lo
   rechaza): se rechazan caracteres de control en nombres de espacio y franja, y un fallo al encolar el aviso ya
   no deshace la resolución (se registra sin datos personales).
8. **El aviso «recibo por revisar» al cancelar solo iba en la respuesta**: se guarda en la reserva (`V33`), se ve
   en Solicitudes con un filtro y se marca como revisado (auditado).
9. Los avisos van al usuario **vinculado hoy** a la ficha, no a quien pidió la reserva. Detección del choque por
   SQLState `23P01` y no por el texto del error.

### B. Trazabilidad (menores)

10. La auditoría de aprobar guarda `sinCoste` y el importe no cobrado.
11. Se guarda la huella (SHA-256) de las normas aceptadas en cada solicitud (`V33`).

### C. Interfaz

12. **Portal, pedir reserva**: mientras se comprueba el día dice «Comprobando…» y, si falla, lo dice (antes decía
    «libre»). Errores enlazados a su campo (`aria-describedby`) y foco al primer campo con error. «1 hora», «2 horas».
    Fechas concretas permitidas («del 22/12/2026 al 18/06/2027»).
13. **Formulario de espacio**: error por campo (aforo, antelaciones) y mensaje propio si el máximo < mínimo.
14. Avisos de éxito (aprobar, rechazar, cancelar) en un `role="status"` siempre presente; foco al aviso.
15. Confirmaciones con verbo («Sí, borrar espacio» / «No, mantenerlo»); el foco vuelve al botón de origen.
16. «Aprobar» desactivado con su explicación enlazada; «Borrar espacio» separado y con estilo de peligro.
17. Portal: «Para anular una reserva aprobada, habla con la entidad». Plurales («1 persona»), horas de franja
    validadas en el cliente (tramos de 15 min, fin después de inicio), textos propios de paginación y ejemplo de
    uso neutro.

### D. Pruebas nuevas

Regresión de cada punto, más: cancelar con el recibo en remesa, bordes de antelación (hoy+mín pasa, hoy+mín−1 no,
hoy+máx pasa), acceso cruzado de cancelar una aprobada de otra entidad y de pedir una franja ajena con espacio
propio, y la subida de Secretaría de `V32` (solo si no se tocó su matriz).

## Fuera de alcance (a `deuda-pruebas.md` o al backlog)

- Reloj inyectable en reservas (las pruebas usan fechas lejos de los bordes de la antelación).
- N+1 al cargar espacios del portal (≤ 100 consultas) y orden del listado sin índice: con volumen real.
- Avisar al borrar la última franja de un espacio activo (deja de poder pedirse); hoy se permite, como en S36.
- Límite de solicitudes por día y hermano (hoy cancelar y volver a pedir no tiene tope de ritmo).
- `V32`: el cambio de `CHECK` de `recibo` bloquea la tabla; en adelante `NOT VALID` + `VALIDATE` aparte.
- Operación: `CREATE EXTENSION btree_gist` necesita privilegio en la base del VPS/RDS: comprobar antes de desplegar.

## Cómo quedó (2026-12-20)

- Hecho todo lo de A, B, C y D salvo:
  - **No borrar la última franja** de un espacio activo: se descartó porque cambia un comportamiento de S36 que
    ya tiene prueba (borrar la franja y luego el espacio). Queda en el backlog como aviso.
  - **Cancelar con el recibo en remesa** y **subida de Secretaría de `V32`** sin prueba propia: en `deuda-pruebas.md`.
- Pruebas nuevas: 9 de integración en `ReservasIT` y `EspaciosIT` (concurrencia de límites, vencidas, archivado,
  baja, cambio de hora, hora pasada, bordes de antelación, aviso al acceso vinculado, nombre con salto de línea,
  recibo por revisar, sin coste en la auditoría, acceso cruzado) y 5 de frontend.
