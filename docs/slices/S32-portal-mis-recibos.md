# S32 · Portal: mis recibos

**Épica:** E6 · **Depende de:** S20, S29 (y S30–S31 para los estados) · **Estado:** pendiente

## Objetivo
Que cada hermano vea en su portal **sus recibos y los que paga por otros** (sus dependientes), con su
estado y lo que queda pendiente, y descargue el **recibo en PDF**, sin tener que preguntar a Tesorería.
Con este *slice* se cierra la épica E6.

## Leer antes
ESPECIFICACION §7 (pagador) · ficha S20 (portal, `FichaDeLaSesion`, dependientes) · S27 (tabla `recibo`,
`pagador_id` fijado al generar) · S29 (estados, cobros, `ReciboPdfService`) · S30 (`REMESADO`) · S31
(`DEVUELTO`, motivos) · S26 (`limite_ventana`).

## Alcance
- Incluye:
  - **Qué recibos ve un hermano** (regla única, en el servidor): los recibos de la entidad activa en los
    que su ficha es el **hermano** del recibo **o** el **pagador** del recibo. El pagador es el que
    quedó fijado al generar o emitir el recibo (S27/S28), así que:
    - un padre ve los recibos de sus hijos que él paga, también los de años anteriores aunque el hijo
      ya no dependa de él o esté de baja;
    - si un dependiente cambia de pagador, el nuevo pagador ve los recibos nuevos, no los antiguos;
    - un dependiente con acceso ve sus propios recibos (aunque los pague otro), pero no los de sus
      hermanos de familia.
    Nadie más: ni otros hermanos, ni otra entidad, ni adivinando el id.
  - **Recibos anulados no se muestran** (el motivo de anulación es interno de Tesorería).
  - **Listado** (`/portal/recibos`): filtro **ejercicio** (por defecto el actual; selector con los
    ejercicios en los que tiene recibos) y **«Solo pendientes»**. Arriba, el **total pendiente**. Por
    recibo: número, concepto, periodo o fecha de cargo, hermano (cuando no es él mismo), importe,
    pendiente y estado con texto claro:
    - `PENDIENTE` → «Pendiente» (y si es domiciliado: «Se cargará en su cuenta»),
    - `PARCIAL` → «Pagado en parte»,
    - `COBRADO` → «Pagado»,
    - `REMESADO` → «Enviado al banco»,
    - `DEVUELTO` → «Devuelto por el banco» con el motivo en lenguaje llano (los textos de S31).
    Diseño en tarjetas (móvil primero), paginado de 50 en 50.
  - **Detalle** (`/portal/recibos/:id`): los datos del listado, la forma de pago (domiciliación o
    ventanilla) y los **pagos registrados** vigentes (fecha, importe, medio). **Sin** la nota del cobro,
    sin cobros anulados, sin IBAN ni DNI. Botón «Descargar PDF».
  - **PDF del recibo:** el mismo de S29 (`ReciboPdfService`), sin DNI ni IBAN, uno por recibo. Límite
    30 descargas por minuto y usuario (el mismo contador de S29). Auditoría `recibo.pdf_portal`.
  - **Inicio del portal:** tarjeta «Recibos» con «N pendientes · X €» (o «Está al día») y enlace al
    listado. Nueva entrada «Mis recibos» en el menú del portal.
  - Si la sesión no tiene ficha vinculada: la misma pantalla explicativa de S20 (`404 sin_ficha` en la
    API).
- No incluye:
  - Pagar en línea (tarjeta, Bizum) ni instrucciones de transferencia con el IBAN de la entidad.
  - Avisos por correo de recibos nuevos o devueltos.
  - Certificado anual de cuotas para Hacienda (va con donativos y modelo 182, E10).
  - Descargar varios recibos en un solo PDF desde el portal.

## Diseño

### Migración
Ninguna. La consulta usa los índices existentes `(entidad_id, hermano_id, …)` y `ix_recibo_pagador`.

### Backend (paquete `tesoreria`)
- `RecibosPortalService`: obtiene la ficha con `MembresiaService.hermanoDeLaSesion()` (nunca del
  navegador) y filtra en la consulta `entidad_id = activa AND estado <> 'ANULADO' AND (hermano_id = :yo
  OR pagador_id = :yo)`. Un id que no cumpla la regla da `404 no_encontrado`, igual que si no existiera.
- `ReciboPdfService.delPortal(id)`: comprueba la regla anterior y reutiliza el generador de S29.
- Vistas propias del portal (`ReciboPortal`, `DetalleReciboPortal`, `CobroPortal`), sin `version`, sin
  notas ni datos de quién registró el cobro.

### API (todas `@SoloSesion`, motivo «Portal: solo recibos propios o que paga, según la ficha de la sesión»)
| Método y ruta | Respuesta | Errores |
|---|---|---|
| `GET /api/portal/recibos?ejercicio=&soloPendientes=&page=` | página + total pendiente + ejercicios con recibos | 404 `sin_ficha` |
| `GET /api/portal/recibos/resumen` | `{pendientes, importePendiente}` para el inicio | 404 `sin_ficha` |
| `GET /api/portal/recibos/{id}` | detalle con pagos | 404 `sin_ficha`, 404 `no_encontrado` |
| `GET /api/portal/recibos/{id}/pdf` | `application/pdf` | 404, 429 `demasiadas_peticiones` |

### Frontend (`features/portal`)
- `recibos.ts` (listado) y `recibo.ts` (detalle), servicio `recibos-portal.service.ts`, rutas hijas del
  portal, entrada de menú y tarjeta en el inicio. Estados vacío («No tiene recibos en este ejercicio»),
  carga y error. Importes en euros con formato español; textos en `es.json`.

## Pruebas obligatorias
- **Regla de visibilidad** (IT con PostgreSQL): hermano sin pagador ve los suyos; padre pagador ve los
  suyos y los de sus hijos; el hijo con acceso ve solo los suyos; tras cambiar el pagador, cada uno ve
  lo que le toca; un hermano sin relación recibe 404 en detalle y PDF.
- **Acceso cruzado entre entidades:** un recibo de la entidad B pedido desde A (detalle y PDF) da 404, y
  no aparece en el listado ni en el resumen.
- Anulados fuera del listado, del resumen y 404 en detalle; total pendiente correcto con parciales y
  devueltos; filtros ejercicio y solo pendientes; paginación.
- Detalle sin nota de cobro ni cobros anulados; PDF sin DNI ni IBAN.
- Sin ficha vinculada → 404 `sin_ficha`; límite de 30 PDF/min → 429; auditoría `recibo.pdf_portal`.
- `PermisosPorEndpointIT` cubre los endpoints nuevos; un usuario sin perfiles de cargo entra igual.
- Frontend: specs del servicio, del listado (filtros en la URL, vacío, error) y del detalle; prueba de
  rutas y menú; e2e del flujo «entrar al portal → mis recibos → detalle → PDF».

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** la ficha sale de la membresía de la sesión; no hay parámetro de hermano.
- **Divulgación (IDOR):** filtro por entidad y por la regla hermano/pagador en la propia consulta;
  mismo 404 para «no existe» y «no es tuyo»; sin DNI, IBAN, notas internas ni motivos de anulación.
- **Denegación de servicio:** paginación de 50 y 30 PDF por minuto y usuario.
- **Repudio:** descarga de PDF auditada (sin datos personales en el detalle de la auditoría).

## Decisiones por defecto (a confirmar)
1. El pagador que cuenta es el **fijado en el recibo**, no el pagador actual de la ficha.
2. Un dependiente con acceso **ve sus propios recibos** aunque los pague otro.
3. Los recibos **anulados no se muestran** en el portal.
4. Del cobro se muestran fecha, importe y medio; **la nota no** (puede ser interna).

## Hecho cuando
- Un pagador ve los recibos de sus dependientes y nadie más ve recibos ajenos (probado con IT, también
  entre entidades).
- El hermano ve estado, pendiente y pagos de cada recibo y descarga su PDF desde el móvil.
- CI verde, `backlog.md` (S32 hecho, E6 completa), `estado.md` y `CHANGELOG.md` al día.
