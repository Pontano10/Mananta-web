# Estabilización de la tesorería (E6: S27–S32) antes del primer cobro real

**Rama:** `claude/project-thread-nx94oh` sobre `main` · **Migración:** `V28` (solo añade) · **Un PR.**

## Estado de partida (2026-12-17)

- Frontend: lint, 391 pruebas (49 ficheros) y build en verde. Aviso conocido del bundle (643 kB > 600 kB).
- Backend: suite completa con PostgreSQL 18 (Testcontainers) en curso; el resultado se añade al PR.
- Revisores de seguridad, técnico y UX sobre `e2319e9..main`. Sin acceso cruzado entre entidades: todas
  las consultas filtran por `entidad_id`, el pain.002 solo cruza con remesas propias, XXE bloqueado.

## Alcance: lo que se corrige

### A. Riesgo de cobrar dos veces o de descuadre (graves)

1. **No se anula a mano un cobro por domiciliación** (`409 cobro_domiciliado`): se usa «marcar devuelto».
   Si un recibo DEVUELTO pierde su cobro de ventanilla, vuelve a DEVUELTO, no a PENDIENTE. Botón oculto
   en la pantalla.
2. **Anular una remesa ya descargada o con la fecha de cobro alcanzada** exige confirmar expresamente que
   el banco no la ha cobrado (`409 remesa_descargada` sin la confirmación). Se guarda cuándo se descargó.
3. **Rechazo del banco:** se pueden aplicar rechazos de un pain.002 a una remesa aún GENERADA (los recibos
   vuelven a DEVUELTO sin crear cobro) y se añade «Remesa rechazada por el banco» para una CARGADA. Aplicar
   un fichero sin devoluciones da `422` y no consume su huella.
4. **pain.002:** el motivo del bloque solo se hereda si el bloque o el grupo están en RJCT; la fecha
   `CreDtTm` se pasa a Madrid y nunca queda antes de la fecha de cobro.
5. **Devolución de un cargo cuyo cobro ya no existe:** no se cuenta ni se crean gastos.

### B. Errores que hoy dan 500 o datos mal colocados (medios)

6. Importes en notación científica en el pain.002 (`1E+600000000`) bloqueaban el servidor: se rechazan.
7. Deshacer generación, retirar o quitar hermanos tras una remesa anulada: `409 recibos_con_movimientos`.
8. Cuota extraordinaria con menos de 1 céntimo por plazo: `422 campo_invalido`.
9. Recibo de gastos de devolución en el **ejercicio de la entidad**, no el año natural.
10. El mensaje del validador XSD ya no llega a los logs (podía llevar un IBAN). El IBAN se valida
    (formato y mod-97) al planificar: un IBAN malo excluye al pagador con motivo, no rompe la remesa; lo
    mismo con un nombre que queda vacío tras transliterar.
11. Mandato que caduca antes de la fecha de cobro: queda fuera de la remesa.
12. `aplicar` devoluciones con límite de peticiones; ids nulos → 422; IBAN corto no rompe el enmascarado.
13. Portal: el motivo bancario de la devolución solo lo ve el pagador; el beneficiario ve «Devuelto».
14. Claves foráneas compuestas de `remesa_adeudo` (pagador y mandato) e índice `recibo (entidad_id,
    hermano_id)` en `V28`.

### C. Interfaz (graves y medios de UX)

15. **Importes:** un único analizador. «12.50» y «12,50» son 12,50 €; «1.234,50» es 1.234,50 €; lo ambiguo
    se rechaza diciendo cómo se ha entendido. Hoy «12.50» se guardaba como 1.250,00 €.
16. Estados de carga y error con su propio texto (hoy salía «no hay recibos» o «no hay morosos» si fallaba
    la red).
17. Fecha del cobro con máximo «hoy»; anular cobro junto al cobro y diciendo cuál; refresco sin parpadeo
    tras cobrar; errores junto a la acción; estilos que faltaban en cobro y cuota del hermano; «Deshacer
    generación» dice cuántos recibos, mes y total; «Copiar del ejercicio anterior» pide confirmación;
    fraccionamiento con botón Guardar; reintento al fallar; volver a elegir el mismo fichero; controles
    táctiles ≥ 24 px.

### D. Pruebas nuevas

Regresión de cada punto anterior, más: pain.002 con PART, UTC a medianoche, rechazo total; calendario de
cuotas con ejercicio que no empieza el día 1 y el 29 de febrero; fecha de cobro en festivo TARGET2 por la
API; concurrencia cargar/anular remesa; reloj fijo en `RemesasIT`.

## Fuera de alcance (a `deuda-pruebas.md` o al backlog)

- Retención del XML del pain.008 (con IBAN): plazo por decidir junto a la política RGPD.
- Auditoría con la lista completa de ids en «volver a remesar» y en el PDF de varios recibos.
- Búsqueda de hermanos acotada con `LIMIT` y límite de peticiones.
- Bloquear el cambio de inicio de ejercicio si ya hay recibos.
- Forma de pago fijada al generar (un mandato firmado después no pasa el recibo a domiciliación): se
  documenta la regla actual.

## Pendiente del banco (sin cambio de código)

- **D-4:** caracteres, versión pain.008.001.08, antelación, **BIC del acreedor** (hoy `NOTPROVIDED`) y
  si admite RCUR tras un FRST devuelto. Probar con una remesa de prueba antes del primer cobro real.
- **D-2:** fichero de devoluciones de ejemplo.
- Antes de cobrar con datos reales: probar restaurar una copia de seguridad.
