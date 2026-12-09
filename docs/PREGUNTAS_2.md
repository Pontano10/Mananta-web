# Mananta web — Preguntas previas (segunda ronda)

Dudas que surgen de las respuestas de [PREGUNTAS.md](PREGUNTAS.md). Mismo formato: cada pregunta
trae una **propuesta**; si no se responde, se aplicará la propuesta. Basta con «OK» para aceptarla.

## Decisiones ya tomadas que se recogen sin preguntar

- **Aislamiento (pregunta 6).** Sin *Row Level Security*: cada usuario tiene asignadas sus entidades y
  todas las consultas se filtran por la entidad activa del token. Se añadirá un filtro común en la
  capa de datos (no consulta a consulta) y pruebas automáticas que intenten leer datos de otra
  entidad, para que un olvido no exponga información.
- **Escalabilidad (pregunta 5).** Desde el principio: backend sin estado (sin sesiones en memoria), toda
  la configuración por variables de entorno, ficheros detrás de una interfaz de almacenamiento S3
  (MinIO en el VPS, S3 en AWS) e imágenes Docker. Pasar a ECS/RDS/S3 no requerirá cambiar el código.
- **Pagador (pregunta 16).** Sin tutor legal; en su lugar, cada miembro puede tener otro miembro como
  **pagador** de sus cuotas.

---

## A. Tipos de entidad: corporación y cofradía

### 1. Diferencias funcionales
Aparte del nombre del tipo, ¿hay alguna diferencia funcional entre una corporación bíblica y una
cofradía? Por ejemplo: el nombre de la sede («cuartel» frente a «casa hermandad»), los cargos
habituales o los actos propios.

**Propuesta:** mismo funcionamiento; el tipo solo cambia el nombre de la sede y los cargos que se
crean por defecto.

**Respuesta:también el nombre de la sede y los cargos habituales y actos propios

### 2. Cargos predefinidos
¿Qué cargos se crean por defecto en cada tipo? Los perfiles base son Administrador, Presidencia,
Tesorería, Secretaría y Hermano; los demás los podría crear cada entidad.

**Propuesta:** los cinco perfiles base en ambos tipos, más estos cargos editables:
- Corporación: Vicepresidencia 1, vicepresidencia 2, ecónomo, responsable figuras, mantenimiento cuartel, jefe de barra, protocolo, vocal.
- Cofradía: En lugar de presidente sería cofrade mayor, vicecofrade, prioste, fiscal, Hermano Mayor, Teniente de Hermano Mayor, Mayordomía, Vocal,camarería.

**Respuesta:**ten en cuenta las modificaciones hechas en la propuesta

## B. Cuota mensual de Mananta a cada entidad

### 3. Cálculo de la cuota
¿Importe fijo igual para todas las entidades, por tramos de número de hermanos o por módulos
contratados?

**Propuesta:** planes por tramos de número de hermanos activos, configurables por el SuperAdmin.

**Respuesta:**ok

### 4. Forma de cobro
¿Cómo se cobra la mensualidad a cada entidad?

**Propuesta:** remesa SEPA mensual generada por Mananta (se reutiliza el módulo de remesas de
Tesorería). Alternativa: pasarela de pago con tarjeta (Stripe o Redsys).

**Respuesta:**ok

### 5. Factura de Mananta a la entidad
¿Mananta emite factura a cada entidad desde la propia aplicación? Si es así, hay que cumplir el
reglamento de sistemas de facturación (**VeriFactu**), que será obligatorio en 2027. Hay que
confirmar las fechas exactas y si aplica a tu situación fiscal.

**Propuesta:** las facturas de Mananta se emiten fuera de la aplicación (con tu programa o gestoría);
la aplicación solo controla altas, planes y cobros.

**Respuesta:**ok

### 6. Impago
¿Qué ocurre si una entidad no paga?

**Propuesta:** aviso al Administrador; tras un periodo de gracia configurable, la entidad pasa a solo
lectura, nunca se borran sus datos.

**Respuesta:**si el superadmin lo decide podrá cortar acceso a todos los miembros de la entidad

### 7. Periodo de prueba
¿Hay un periodo de prueba gratuito para entidades nuevas?

**Propuesta:** sí, configurable por el SuperAdmin (por ejemplo, 30 días).

**Respuesta:**ok

## C. Facturas y donativos emitidos por la entidad

### 8. Qué factura la entidad
¿A quién y por qué conceptos emite facturas una entidad (alquiler de la sede, publicidad,
patrocinios…)?

**Propuesta:** facturas simples a terceros con concepto libre, activables por entidad.

**Respuesta:**ok

### 9. VeriFactu en las entidades
Si la entidad emite facturas desde Mananta, Mananta pasa a ser su programa de facturación y debe
cumplir VeriFactu (registro encadenado, código QR y envío a la AEAT). Es una parte grande del
desarrollo.

**Propuesta:** dejar la emisión de facturas para una fase posterior a la primera versión y diseñarla
directamente con VeriFactu.

**Respuesta:**ok

### 10. Donativos
¿Qué se necesita de los donativos: el certificado PDF para el donante, el fichero del **modelo 182**
para presentar en la AEAT, o ambos?

**Propuesta:** registro de donativos con el NIF del donante, certificado PDF anual y fichero del
modelo 182, activable por entidad.

**Respuesta:**ok

## D. Cuotas y pagador

### 11. Recibos de un mismo pagador
Si un pagador paga las cuotas de varios hermanos (por ejemplo, una familia), ¿se genera un recibo
por hermano cargado en la cuenta del pagador, o un único recibo agrupado?

**Propuesta:** un recibo por hermano, para conservar el histórico de cada uno, agrupados en un único
cargo bancario por pagador.

**Respuesta:**ok

### 12. Pago online
¿Los hermanos podrán pagar recibos pendientes o cuotas extraordinarias desde el portal (tarjeta o
Bizum)?

**Propuesta:** no en la primera versión; el diseño lo permitirá más adelante.

**Respuesta:**ok

## E. Portal del hermano: tablón, calendario y reservas

### 13. Tablón de anuncios
¿Quién publica en el tablón? ¿Los anuncios pueden ir dirigidos a todos o solo a un grupo de
hermanos? ¿Se avisa por correo al publicar?

**Propuesta:** publican Secretaría y quien tenga permiso de edición en el módulo; a todos o a una
selección; aviso por correo opcional en cada publicación; fecha de caducidad opcional.

**Respuesta:**ok

### 14. Calendario
¿Los eventos del calendario son visibles para todos los hermanos o pueden ser privados (por ejemplo,
solo para la junta)? ¿Se exporta al calendario del móvil?

**Propuesta:** visibilidad «todos» o «solo cargos», y suscripción en formato iCal para el móvil.

**Respuesta:**la suscripción en formato iCal para el móvil se puede dejar para una siguiente versión

### 15. Espacios reservables
¿Qué se puede reservar: solo la sede completa o también salas o espacios concretos?

**Propuesta:** la entidad define uno o varios espacios reservables.

**Respuesta:**ok

### 16. Funcionamiento de las reservas
¿Por días completos, medio día o por horas? ¿Quién aprueba la solicitud? ¿Tiene coste para el
hermano?

**Propuesta:** por franjas configurables; aprueba Secretaría o quien tenga permiso en el módulo; coste
opcional, que genera un recibo en Tesorería; aviso por correo al aprobar o rechazar.

**Respuesta:**ok

### 17. Reservas en el calendario
¿Las reservas aprobadas aparecen en el calendario de los hermanos?

**Propuesta:** sí, como «ocupado», sin mostrar quién reserva.

**Respuesta:**ok

## F. Interfaz y alcance

### 18. Tecnología del frontend
Confirmaste que habrá frontend, pero no la tecnología.

**Propuesta:** Angular, igual que el portal de auth-server, con diseño adaptable para usarlo cómodamente
desde el móvil.

**Respuesta:**ok

### 19. Aplicación móvil
¿Hace falta una aplicación móvil instalable?

**Propuesta:** no; una web adaptable que se puede instalar en la pantalla de inicio (PWA) es suficiente
al principio.

**Respuesta:**ok

### 20. Alcance y orden (pregunta 33 sin responder)
Con los módulos nuevos (tablón, calendario, reservas, cuota de Mananta, facturas y donativos):

**Propuesta de orden:**
1. Base: proyecto, auth-server, entidades, SuperAdmin y Administrador.
2. Perfiles y matriz de permisos.
3. Censo de hermanos (con importación, antigüedad y pagador).
4. Portal del hermano: tablón, documentos publicados y calendario.
5. Secretaría: convocatorias, actas, documentos y envíos.
6. Tesorería I: cuotas, recibos, cobros manuales y remesas SEPA con devoluciones.
7. Tesorería II: ingresos y gastos, facturas de proveedores.
8. Reservas de espacios.
9. Cuota de Mananta a las entidades (planes, cobro, impago).
10. Donativos y modelo 182.
11. Facturas emitidas con VeriFactu.

La **primera versión** para entidades reales serían los puntos 1 a 6, más el 9 si queréis cobrar desde
el principio.

**Respuesta:**ok
