# S43 · Facturas a terceros con VeriFactu (apagado)

**Épica:** E11 · **Depende de:** S33, S41 · **Estado:** hecho, **apagado en toda la aplicación**

## Objetivo
Dejar Mananta lista para que una entidad emita facturas con VeriFactu, sin usarlo todavía (petición del responsable,
2026-12-23). Mientras el interruptor general esté apagado, nadie ve el módulo, su API no existe y no se envía nada.

## Normativa (comprobada el 2026-12-23)
- RD 1007/2023 y Orden HAC/1177/2024 (registros, huella, QR, declaración responsable). RDL 43/2026: quienes usan
  programas de facturación tienen hasta el **6-10-2028**. Los fabricantes deben ofrecerlos adaptados ya desde el
  29-07-2025: por eso la facturación solo puede encenderse con VeriFactu completo.
- Solo se admite la modalidad **VERI\*FACTU** (envío inmediato a la AEAT; sin firma de registros ni registro de eventos).
- Contenido de la factura: RD 1619/2012. Simplificada hasta 400 € con IVA.
- Canarias, Ceuta y Melilla (sin IVA) y los territorios forales quedan fuera.

## Alcance
- **Interruptor general** `MANANTA_FACTURACION_HABILITADA` (`false`). Encendido sin certificado, productor, versión o
  declaración, la aplicación no arranca. Después, cada entidad activa el módulo como los demás.
- **Tipos:** completa (F1), simplificada (F2) y rectificativas por diferencias (R1, R4 y R5). IVA 21, 10, 4 o exenta
  por el art. 20. Numeración por serie y año (`F-2026-0001`, `S-…`, `R-…`).
- **Registros** de alta y anulación encadenados con SHA-256, en la misma transacción que la factura.
- **Envío** en segundo plano, en orden, respetando la espera que pide la AEAT; reintentos como mucho cada hora con
  `Incidencia=S`; la respuesta perdida se reconoce por el «duplicado».
- **Rechazos:** se ven en pantalla; se reenvía como subsanación o se anula.
- **PDF** con el QR arriba (35 mm, nivel M) y sus dos textos.
- **Declaración responsable** en pantalla, con los datos del productor.

## API (`/api/facturacion`, 404 si está apagada)
| Ruta | Permiso | Errores propios |
|---|---|---|
| `GET /facturas`, `GET /facturas/{id}`, `GET /estado`, `GET /declaracion-responsable` | `FACTURACION:VER` | 404 |
| `POST /facturas` | `EDITAR` | 422 `datos_fiscales_incompletos` |
| `POST /facturas/{id}/rectificar` | `EDITAR` | 409 `factura_no_rectificable`, `factura_anulada`, `factura_sin_respuesta` |
| `POST /facturas/{id}/anular` | `EDITAR` | 409 `factura_anulada`, `factura_sin_respuesta`, `factura_con_rectificativas` |
| `POST /facturas/{id}/reenviar` | `EDITAR` | 409 `factura_no_rechazada`, `factura_sin_respuesta` |
| `GET /facturas/{id}/pdf` | `EDITAR` | 429 |

## Amenazas (STRIDE breve)
- **Acceso cruzado:** todas las consultas llevan `entidad_id`; FK compuestas; IT desde B.
- **Manipulación:** *triggers* impiden cambiar o borrar facturas, líneas y registros; huella encadenada.
- **Repudio:** auditoría de emitir, rectificar, anular, reenviar y descargar (sin NIF).
- **Fuga:** NIF, domicilio y XML cifrados; con solo `VER`, NIF tapado; se tapan los NIF de los errores de la AEAT.
- **Suplantación del envío:** certificado de cliente; en `PRODUCCION` no se puede cambiar la dirección de la AEAT.
- **Abuso:** clave de idempotencia por formulario; PDF 20 por minuto.

## Fuera de alcance
Factura electrónica entre empresas (**S51**), destinatarios extranjeros, retención de IRPF, recargo de equivalencia,
inversión del sujeto pasivo, sustitución de simplificadas (F3), apunte automático en el libro, envío por correo y modalidad
no VERI\*FACTU.

## Hecho cuando
Con el interruptor apagado no hay rastro del módulo; encendido en pruebas, se emite, se rectifica y se anula, los
mensajes cumplen los esquemas de la AEAT, las huellas coinciden con los ejemplos oficiales y B no ve nada de A.

Para encenderlo: `docs/verifactu.md`.
