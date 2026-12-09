# Mananta web — Preguntas previas al desarrollo

Cuestiones que hay que resolver antes de redactar `CLAUDE.md`, `backlog.md`, la arquitectura y los
*slices*. Cada pregunta trae una **propuesta**: si no se responde, se aplicará la propuesta.

Para responder, escribe debajo de cada pregunta, en la línea **Respuesta**. Basta con «OK» para
aceptar la propuesta.

## Contexto: qué ofrecen ya auth-server y sendmail

**Multicliente con grupos de auth-server.** Cada asociación o cofradía puede ser un **grupo** de
auth-server (código estable, nombre y atributos propios de la aplicación). Con el modo
*multigrupo*, el token indica qué entidad está activa y la persona que pertenece a varias la elige al
entrar, sin tener otra cuenta. El backend de Mananta puede crear entidades (grupos) e invitar usuarios
por correo mediante la API de máquina de auth-server (`groups.write`, `users.invite`…), de modo que
los administradores de las entidades no necesitan usar el portal de auth-server.
Referencias: `auth-server/docs/GRUPOS.md`, `MULTIGRUPO.md`, `ADMINISTRACION_POR_MAQUINAS.md`,
`ATRIBUTOS_E_INVITACIONES.md`.

**Los perfiles por entidad no deben ser roles de auth-server.** Un rol asignado directamente a una
persona en auth-server vale en todas sus entidades: quien sea Tesorero en la cofradía A y solo
hermano en la B sería Tesorero en ambas. Propuesta: auth-server gestiona la **identidad** y la
**pertenencia a entidades**; Mananta gestiona en su propia base de datos los **perfiles y permisos de
cada entidad**.

**sendmail** ofrece `sendmail-spring-boot4-starter` (Boot 4.1) y el transporte `sendmail-smtp-jakarta`
(Java 17+), con texto, HTML, adjuntos, envío asíncrono y lotes.

---

## A. Arquitectura e integración

### 1. Interfaz de usuario
El documento de especificación solo habla de API. ¿Habrá interfaz web?

**Propuesta:** frontend Angular en el mismo repositorio (como `portal-admin` de auth-server), con un
BFF para que los tokens no lleguen al navegador.

**Respuesta:Si, habrá un frontend en el que el usuario interactuará con el backend y podrá acceder a los distintos módulos a los que tenga permiso

### 2. Instancia de auth-server
¿Mananta tendrá su propio auth-server, desplegado desde `Pontano10/auth-server`, separado del que usa
stargold (`construk/auth-server`)?

**Propuesta:** sí, una instancia propia.

**Respuesta:ok

### 3. Cómo se incorporan las librerías
**Propuesta:** `sendmail` como dependencia Maven (`sendmail-spring-boot4-starter` y
`sendmail-smtp-jakarta`) y `auth-rs-lib` para validar tokens. Antes de empezar se comprobará si están
publicadas; si no lo están, se compilarán desde `Pontano10/auth-server` y `Pontano10/sendmail`.

**Respuesta:ok

### 4. SuperAdmin
¿El SuperAdmin de Mananta es la misma persona que el superadmin de auth-server, o es otro rol solo
dentro de Mananta?

**Propuesta:** un rol propio de Mananta, porque el superadmin de auth-server controla todo el
servidor de identidad.

**Respuesta:ok

### 5. Despliegue
¿Dónde se desplegará? ¿Hay ya dominio?

**Propuesta:** VPS con Docker Compose, igual que `auth-server/deploy/vps`.

**Respuesta:En un primer momento VPS con Docker Compose, pero se quedará preparado para permitir su escalabilidad y si creciera mucho el número de usuarios desplegarlo en AWS (ECR,ECS,S3,RDS,LB,WAF...)

## B. Multicliente

### 6. Aislamiento de datos
**Propuesta:** una sola base de datos con una columna `entidad_id` en cada tabla, reforzada con *Row
Level Security* de PostgreSQL, para que un error en el código no pueda mostrar datos de otra entidad.

**Respuesta:me vale con que cada usuario tenga asignadas las entidades a las que pertenece y relacionar las distintas tablas de forma que sólo pueda ver dichas entidades.

### 7. Personas en varias entidades
¿Una persona puede pertenecer a varias entidades a la vez (por ejemplo, hermano de dos cofradías)?

**Propuesta:** sí; elige la entidad al entrar y puede cambiar sin volver a iniciar sesión.

**Respuesta:ok

### 8. Datos de cada entidad
Además del nombre, ¿qué configura cada entidad? Por ejemplo: CIF, dirección, logotipo, IBAN,
identificador de acreedor SEPA, ejercicio contable, colores.

**Propuesta:** todos los anteriores.

**Respuesta:ok

### 9. Tipos de entidad
¿Asociación y cofradía son el mismo tipo con distinto nombre, o tienen funcionalidades distintas?

**Propuesta:** un único tipo con un campo «tipo» que solo cambia la terminología (socio / hermano).

**Respuesta:Será corporación y cofradía. Corporación se refiere a las corporaciones bíblicas existentes en Puente Genil (asociación civico-cultural) y en ambos la terminología es hermano

### 10. Cobro a las entidades
¿Mananta cobrará a las entidades por usarlo (planes, límites)?

**Propuesta:** no, de momento.

**Respuesta:la idea es cobrar a cada entidad una mensualidad por la explotación de la aplicación

## C. Perfiles y permisos

### 11. Presidencia y matriz de permisos
El documento dice que el Administrador da a Presidencia visibilidad y permisos de edición sobre los
módulos. ¿Se interpreta como una **matriz configurable por entidad** (perfil × módulo ×
ninguno/ver/editar)?

**Propuesta:** sí, y aplicarla a todos los perfiles, no solo a Presidencia.

**Respuesta:**ok

### 12. Varios perfiles
¿Una persona puede tener varios perfiles a la vez (por ejemplo, Secretaría y Tesorería)?

**Propuesta:** sí; sus permisos se suman.

**Respuesta:**ok

### 13. Miembros sin cargo
¿Los socios o hermanos sin cargo tendrán acceso a la aplicación?

**Propuesta:** un perfil **Miembro** con un portal propio para ver sus datos, sus recibos, y las actas
y documentos que se le compartan.

**Respuesta:**Lo que indicas en la propuesta y además podrán ver el tablón de anuncios y documentos que publique el secretario y podrá visualizar un calendario en el que el secretario marcará los eventos que considere, tb podrá solicitar la reserva de la corporación o casa hermandad si la entidad habilita esta funcionalidad 

### 14. Otros cargos
¿Hay más cargos (vicepresidencia, vocales, mayordomía…)?

**Propuesta:** perfiles personalizados que crea cada Administrador, además de los predefinidos.

**Respuesta:**ok

## D. Miembros (censo)

### 15. Censo frente a usuarios
¿Todos los miembros tienen que tener usuario? Muchos (mayores o menores de edad) no tendrán correo ni
entrarán nunca.

**Propuesta:** separar el **censo de miembros**, que gestiona la entidad, de los **usuarios con
acceso**, que son opcionales y van vinculados a una ficha del censo.

**Respuesta:**ok

### 16. Datos de la ficha
¿Qué datos lleva la ficha de un miembro?

**Propuesta:** número de miembro, nombre, DNI, fecha de nacimiento, fechas de alta y baja, contacto,
IBAN con mandato SEPA, categoría o tipo de cuota, y tutor legal si es menor.

**Respuesta:**ok, lo del tutor legal no será necesario, si la persona que le pague la cuota en el caso de que transfiera ese pago a otro miembro

### 17. Altas, bajas y antigüedad
¿Se necesita historial de altas y bajas, y cálculo de antigüedad (muchas cofradías ordenan a los
hermanos por antigüedad)?

**Propuesta:** sí.

**Respuesta:**ok

### 18. Importación inicial
¿Hace falta importar los miembros desde Excel o CSV al dar de alta una entidad?

**Propuesta:** sí.

**Respuesta:**ok

## E. Tesorería

### 19. Contabilidad
¿Contabilidad completa por partida doble (Plan de Contabilidad de entidades sin fines lucrativos) o un
libro de ingresos y gastos?

**Propuesta:** empezar con ingresos y gastos por categorías, con un diseño preparado para ampliarlo
después a partida doble.

**Respuesta:**ok

### 20. Remesas bancarias
¿Los recibos domiciliados se generan como fichero **SEPA XML (pain.008)** para subirlo al banco? ¿Se
importan también las devoluciones?

**Propuesta:** sí a ambas.

**Respuesta:**ok

### 21. Cuotas ordinarias
¿Con qué periodicidad (anual, semestral, mensual)? ¿Hay importes distintos por categoría (adulto,
menor, jubilado, familia)?

**Propuesta:** periodicidad e importes configurables por entidad y categoría.

**Respuesta:**ok

### 22. Cuotas extraordinarias
¿Se asignan a todos los miembros o a una selección (por ejemplo, quienes salen en procesión o
participan en un evento)?

**Propuesta:** a una selección, que puede ser «todos».

**Respuesta:**ok

### 23. Facturas de proveedores
¿Solo se registran, con el PDF adjunto, o también se controlan pagos y vencimientos?

**Propuesta:** registro con PDF adjunto, estado de pago y fecha de vencimiento.

**Respuesta:**ok

### 24. Facturas emitidas e impuestos
¿La entidad emite facturas o certificados de donativos (modelo 182)?

**Propuesta:** fuera de la primera versión.

**Respuesta:**si puede emitirlos, pero que sea configurable por entidad

### 25. Cobros por otras vías
¿Hay cobros en efectivo o por transferencia que se registran a mano?

**Propuesta:** sí.

**Respuesta:**ok

## F. Secretaría

### 26. Actas
¿Se redactan dentro de la aplicación (editor de texto enriquecido) o se sube el documento? ¿Hay un
flujo de borrador, aprobación y firma?

**Propuesta:** redacción en la aplicación con estados borrador → aprobada, y exportación a PDF.

**Respuesta:**ok

### 27. Convocatorias
¿La aplicación gestiona también las convocatorias de reuniones y asambleas (orden del día, asistentes,
quórum)?

**Propuesta:** sí, enlazadas al acta correspondiente.

**Respuesta:**ok

### 28. Almacenamiento de documentos
¿Dónde se guardan los documentos?

**Propuesta:** almacenamiento compatible con S3 (MinIO en el VPS), con carpetas por entidad y límite
de tamaño.

**Respuesta:**ok

### 29. Envío de documentos por correo
¿Se envían como adjunto o como enlace seguro con caducidad? ¿Hay que registrar a quién se envió y
cuándo?

**Propuesta:** enlace seguro con caducidad (por seguridad y por tamaño) y registro de envíos.

**Respuesta:**ok

## G. Aspectos transversales

### 30. Idiomas
¿Solo español, o también catalán, valenciano, euskera o gallego?

**Propuesta:** español, con la interfaz preparada para traducirse.

**Respuesta:**ok

### 31. RGPD
Habrá datos de menores, DNI e IBAN.

**Propuesta:** auditoría de accesos y cambios, datos sensibles cifrados en la base de datos, y
exportación y supresión de datos personales.

**Respuesta:**ok

### 32. Correo de cada entidad
¿Cada entidad envía desde su propio buzón (SMTP propio) o todas desde uno común de Mananta?

**Propuesta:** buzón común de Mananta, con el nombre de la entidad como remitente y la posibilidad de
configurar un SMTP propio más adelante.

**Respuesta:**ok

### 33. Alcance de la primera versión
**Propuesta de orden:**
1. Base multicliente con SuperAdmin y Administrador.
2. Censo de miembros.
3. Perfiles y matriz de permisos.
4. Secretaría.
5. Tesorería.

**Respuesta:**

## H. Forma de trabajo

### 34. Metodología
¿Se replica la de auth-server: `CLAUDE.md`, hoja de ruta con *slices*, `docs/plan/estado.md`,
decisiones registradas (ADR) y los comandos `/siguiente-slice` y `/estabilizar`?

**Propuesta:** sí, adaptada a Mananta, con `backlog.md` como indica la especificación.

**Respuesta:**ok

### 35. Ramas
¿Se trabaja en ramas con un pull request por *slice*, que tú revisas e integras en `main`?

**Propuesta:** sí.

**Respuesta:**ok
