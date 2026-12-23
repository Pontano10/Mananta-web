# S44 · Protección de datos (RGPD)

**Épica:** ET · **Depende de:** S15 · **Estado:** en revisión

## Objetivo
Que cada entidad pueda atender los derechos de sus hermanos (acceso, portabilidad y supresión) sin tocar la base
de datos, que los datos se borren solos cuando ya no hay obligación de guardarlos y que la entidad tenga su registro
de actividades de tratamiento y los textos informativos listos.

## Normativa (comprobada el 2026-12-23)
- **RGPD** (Reglamento (UE) 2016/679), sin cambios en vigor: la reforma «Ómnibus digital» (2025/0360 COD) sigue en
  tramitación. Arts. 12.3 (respuesta en un mes), 13 (información), 15 (acceso), 17 (supresión; 17.3.b y e: no se
  borra lo que una ley obliga a conservar ni lo necesario para reclamaciones), 20 (portabilidad: formato
  estructurado, de uso común y lectura mecánica), 28 (encargado), 30 (registro de actividades).
- **Art. 9.2.d RGPD:** en una **cofradía** la pertenencia revela creencias religiosas (categoría especial); el
  tratamiento es lícito por ser miembros de una entidad religiosa sin ánimo de lucro, y los datos no salen de ella
  sin consentimiento. En una corporación bíblica (cívico-cultural) se trata como dato ordinario. **A confirmar.**
- **LOPDGDD** (LO 3/2018) art. 32 (bloqueo): lo que se conserva tras una supresión solo queda a disposición de
  jueces, Ministerio Fiscal y administraciones, y se destruye al acabar el plazo (informe AEPD sobre conservación).
  Art. 7: los menores de 14 años ejercen sus derechos por medio de sus padres o tutores.
- **Plazos de conservación:** Código de Comercio art. 30 (6 años de libros y justificantes; para las asociaciones
  se aplica por prudencia), LGT art. 66 (4 años), LO 1/2002 art. 14 (libro de socios y contabilidad de las
  asociaciones), RDL 19/2018 art. 43 (13 meses para reclamar un adeudo no autorizado).

## Alcance
**Incluye**
1. **Exportación** de todos los datos de un hermano en un JSON (ficha completa en claro, periodos, mandatos,
   solicitudes de cambio, recibos y cobros, adeudos, asistencia, reservas, donativos, avisos y envíos). Desde la
   ficha (Gestión) y desde «Mis datos» del portal (los propios).
2. **Supresión** de una ficha de baja: borra en el momento lo que no hace falta guardar y **bloquea** lo mínimo que
   obliga la ley (número, nombre y apellidos, periodos, recibos, cobros, asistencia en actas, reservas). La ficha
   desaparece del censo, de los listados, de la búsqueda y de la exportación. A los **6 años** desde el 31 de
   diciembre del año de la última operación económica, una tarea diaria **anonimiza** lo bloqueado.
3. **Retención automática** de los adeudos SEPA: el fichero XML de cada remesa y la copia del IBAN de sus adeudos se
   borran a los **14 meses** de la fecha de cobro (13 meses de reclamación más uno de margen). Cierra la deuda de E6.
4. **Registro de actividades de tratamiento** (art. 30.1) de la entidad en PDF, con sus datos y las actividades de
   los módulos encendidos, y **cláusula informativa** (art. 13) en el portal (`/portal/privacidad`).
5. **Textos legales** de partida en `docs/legal/`: contrato de encargado del tratamiento (art. 28) entre Mananta y
   cada entidad, política de privacidad de Mananta y política de retención. **Deben revisarlos un asesor.**

**No incluye:** registro de solicitudes de derechos con plazos (propuesta para más adelante), purga de la auditoría
(es de solo inserción, exige migración propia), supresión de donantes que no son hermanos (sigue en Donativos),
borrar la cuenta en auth-server (es de la persona), consentimientos de imagen o de comunicaciones comerciales.

## Diseño
**Contrato común:** `comun.privacidad.DatosPersonalesHermano`, que implementa cada módulo que guarda datos de un
hermano (censo, acceso, tesorería, secretaría, tablón, documentos, reservas, donativos). Métodos: `exportar`,
`impedimentos`, `ultimaOperacion`, `suprimir`, `anonimizar`. El censo los recorre sin depender de esos módulos
(no crea ciclos) y todos trabajan con la entidad activa y `entidad_id` explícito.

**Migración V44:** `hermano.suprimido_el`, `hermano.conservar_hasta`, `hermano.anonimizado_el`;
`remesa_adeudo.iban_cifrado` admite nulo y `remesa.datos_purgados_el`; índices para las tareas.

**Al suprimir** (en una transacción):
- Ficha: se borran DNI y su huella, nacimiento, sexo, correo, teléfono, dirección, CP, localidad, provincia, IBAN,
  observaciones y pagador. Se borran sus solicitudes de cambio.
- Acceso: la membresía (ya de baja) se desvincula de la ficha. Tesorería: se borra su fraccionamiento propio.
- Tablón y documentos: se borra su selección como destinatario. Envíos: se revocan sus enlaces y el nombre copiado
  pasa a «Hermano suprimido». Donativos: el donante se desvincula de la ficha (sus datos siguen la retención fiscal).
- Se queda: número, nombre y apellidos, periodos, recibos, cobros, adeudos, asistencia, reservas.

**Impedimentos** (`409 supresion_impedida`, con la lista): no está de baja; tiene acceso vigente; recibos
pendientes, parciales, en remesa o devueltos (como titular o como pagador); reservas pendientes o aprobadas futuras.

**API**
| Ruta | Permiso | Errores |
|---|---|---|
| `GET /api/censo/hermanos/{id}/datos-personales` | `CENSO:EDITAR` | 404, 409 `datos_suprimidos`, 429 |
| `GET /api/censo/hermanos/{id}/supresion` (comprobación previa) | `CENSO:EDITAR` + `CONFIGURACION:EDITAR` | 404 |
| `POST /api/censo/hermanos/{id}/supresion` (`{numero}` para confirmar) | `CENSO:EDITAR` + `CONFIGURACION:EDITAR` | 404, 409 `supresion_impedida` / `datos_suprimidos`, 422 |
| `GET /api/portal/mis-datos/exportacion` | sesión con ficha | 404, 429 |
| `GET /api/entidad/privacidad/registro-actividades` (PDF) | `CONFIGURACION:VER` | — |
| `GET /api/entidad/privacidad/clausula` | sesión | — |

Una ficha suprimida devuelve `409 datos_suprimidos` al editarla, darla de alta otra vez, darle acceso o tocar sus
periodos y mandatos. Su ficha se puede abrir (desde un recibo) y muestra solo número, nombre y la fecha de
supresión. Límite: 10 exportaciones por hora y persona (en la auditoría). Todo queda auditado sin valores.

**Pantallas:** en la ficha, sección «Protección de datos» con «Descargar sus datos» y, si está de baja, «Suprimir
datos» (diálogo con lo que se borra, lo que se conserva y hasta cuándo, y el número del hermano para confirmar). En
el portal, «Descargar mis datos» en «Mis datos» y página «Privacidad». En Configuración, «Registro de actividades».

## Pruebas obligatorias
Autorización por endpoint (matriz automática), acceso cruzado (exportar o suprimir una ficha de B desde A → 404),
cada impedimento, qué se borra y qué se conserva en cada módulo, ficha suprimida fuera del censo y de los listados,
anonimización al vencer el plazo (y no antes), purga de remesas a los 14 meses, idempotencia (suprimir dos veces →
409), exportación del portal solo de la propia ficha, PDF del registro, migración V44.

## Amenazas (STRIDE breve)
- **Acceso cruzado / IDOR:** todo con la entidad de la sesión; una ficha de otra entidad da 404.
- **Exfiltración:** la exportación lleva datos en claro → exige EDITAR, límite por hora y auditoría.
- **Borrado por error o malicioso:** solo de baja, Administrador por defecto, confirmación con el número y
  auditoría; lo contable no se borra nunca antes de plazo.
- **Fuga en registros:** la auditoría guarda solo ids y recuentos; el JSON no se guarda en el servidor.

## Hecho cuando
Las rutas existen con sus permisos, las pruebas pasan en la CI, el portal y la ficha ofrecen la descarga, la
supresión deja solo lo previsto, las tareas de anonimización y purga funcionan y los textos están en `docs/legal/`.
