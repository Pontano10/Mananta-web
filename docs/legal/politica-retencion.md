# Política de retención de datos

> **Borrador** (S44). Plazos por defecto de Mananta, a confirmar por cada entidad con su asesor. Cuando una ley obliga
> a conservar, no cabe la supresión (art. 17.3.b RGPD); lo conservado queda **bloqueado** (art. 32 LOPDGDD): solo a
> disposición de jueces, Ministerio Fiscal y administraciones, y se destruye al acabar el plazo.

| Dato | Plazo | Cómo se borra | Norma |
|---|---|---|---|
| Ficha de un hermano en alta | Mientras sea hermano | — | Art. 6.1.b RGPD; art. 14 LO 1/2002 |
| Ficha de un hermano de baja | Hasta que pida la supresión (o la entidad la decida) | **Automático** desde la ficha: se borran ya DNI, contacto, nacimiento, sexo, IBAN, observaciones, pagador y solicitudes | Art. 17 RGPD |
| Número, nombre, periodos y datos contables de un hermano suprimido | 6 años desde el 31-12 del año de su última operación económica (`mananta.privacidad.anios-conservacion`) | **Automático**: tarea diaria que anonimiza la ficha (pasa a «Hermano suprimido») | Código de Comercio art. 30; LGT art. 66 |
| Fichero XML de una remesa y copia del IBAN de sus adeudos | 14 meses desde la fecha de cobro (`mananta.privacidad.meses-remesa`) | **Automático**: tarea diaria; quedan importes, referencias y los 4 últimos dígitos | RDL 19/2018 art. 43 (13 meses para reclamar) |
| Recibos, cobros, remesas, libro de ingresos y gastos, facturas recibidas | 6 años desde el fin del ejercicio | **A mano** por ahora (sin purga automática) | Código de Comercio art. 30; LGT art. 66 |
| Donantes, donativos, certificados y huella del modelo 182 | 6 años desde el fin del año del donativo | **A mano** por ahora | Ley 49/2002; LGT art. 66 |
| Actas aprobadas y su asistencia | Permanente (libro de actas) | — | Art. 14 LO 1/2002 |
| Correos enviados (cola de salida) | 90 días | **Automático** (`mananta.correo.retencion`) | Minimización |
| Enlaces de envío seguro | Caducan en 1–90 días; su registro sigue al del envío | Caducidad automática | Minimización |
| Sesiones | Al cerrar sesión o caducar | **Automático** | — |
| Registro de auditoría | Sin purga todavía (tabla de solo inserción) | Pendiente: exige una migración propia | Art. 5.2 RGPD (responsabilidad proactiva) |
| Copias de seguridad | [35] días | Rotación (S45) | — |

**Pendiente de decidir:** plazo de la auditoría (se propone 6 años para lo contable y 2 para los accesos) y purga
automática de la contabilidad y los donativos pasados sus plazos.
