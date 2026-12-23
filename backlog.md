# Mananta web — Backlog

Única lista de trabajo del proyecto. Cada *slice* es una unidad vertical entregable en **un PR**
(migración → dominio → API → frontend → pruebas → documentación).

- **Estado:** `pendiente` · `en curso` · `hecho`.
- **Ficha:** prompt detallado en `docs/slices/`. Los *slices* sin ficha se refinan con
  `/refinar-slice Sxx` antes de implementarlos.
- **v1:** alcance de la primera versión para entidades reales (épicas 0–6, 9 y los *slices*
  transversales S44–S45).
- Criterios comunes a todos los *slices* (no se repiten): CLAUDE.md §6 y §10. En especial, pruebas de
  **autorización** y de **acceso cruzado entre entidades** en todo endpoint nuevo.

## Resumen

| Épica | Slices | v1 |
|---|---|---|
| E0 Cimientos técnicos | S01–S07 | Sí |
| E1 Plataforma y entidades | S08–S11 | Sí |
| E2 Perfiles, permisos y accesos | S12–S14 | Sí |
| E3 Censo de hermanos | S15–S19 | Sí |
| E4 Portal del hermano | S20–S23 | Sí |
| E5 Secretaría | S24–S26 | Sí |
| E6 Tesorería I: cuotas, recibos y remesas | S27–S32, S49–S50 | Sí (S49 y S50 no) |
| E7 Tesorería II: contabilidad y proveedores | S33–S35 | No |
| E8 Reservas | S36–S37 | No |
| E9 Suscripción de Mananta | S38–S40 | Sí |
| E10 Donativos | S41–S42 | No |
| E11 Facturación emitida (VeriFactu) | S43, S51 | No |
| ET Transversales | S44–S48 | S44–S45 |

---

## E0 · Cimientos técnicos

### S01 · Esqueleto del backend — `hecho` — ficha ✔
Depende de: —
Proyecto Spring Boot 4.1.x con Java 25 y Maven Wrapper en `backend/`: Web, Validation, Security,
Actuator, Data JPA, Flyway, PostgreSQL, springdoc-openapi, Testcontainers. Paquetes de dominio
vacíos, `ProblemDetail` común, primera migración, prueba de arranque con PostgreSQL 18, pruebas de
arquitectura (ArchUnit), Dockerfile y CI en GitHub Actions.
**Hecho cuando:** `./mvnw verify` verde en CI con JDK 25; `/actuator/health` responde; Swagger UI
visible solo en perfil `dev`.

### S02 · Esqueleto del frontend — `hecho` — ficha ✔
Depende de: —
Angular 22 en `frontend/`: estructura por funcionalidades, layout adaptable con menú, rutas
perezosas, i18n en español con ficheros de traducción, tema con colores configurables por entidad
(variables CSS), interceptores HTTP (CSRF, errores), página de error y de «sin permiso». CI de lint,
pruebas y build.
**Hecho cuando:** `npm run build` y `npm test` verdes en CI; layout usable a 360 px de ancho.

### S03 · Entorno de desarrollo — `hecho` — ficha ✔
Depende de: S01
`deploy/dev/compose.yaml` con PostgreSQL 18, SeaweedFS, Mailpit y auth-server (imagen construida desde
`Pontano10/auth-server`). Configuración importable de la aplicación `MANANTA` en
`config/auth-server/mananta.json` (clientes web y de máquina, roles `superadmin` y `hermano`; el
webhook y Back-Channel Logout se configuran en S45 porque exigen HTTPS). Script de arranque y `.env.example`.
**Hecho cuando:** un único comando levanta todo; se puede entrar en auth-server con usuarios
sintéticos; la guía `docs/DESARROLLO.md` explica cómo.

### S04 · Login con auth-server (BFF) — `hecho` — ficha ✔
Depende de: S01, S02, S03
Cliente OIDC confidencial (código + PKCE), sesión en PostgreSQL (Spring Session JDBC), cookie
`HttpOnly`/`Secure`/`SameSite=Lax`, CSRF, `GET /api/yo`, cierre de sesión local y en auth-server,
Back-Channel Logout. Tabla `usuario` vinculada por `sub`.
**Hecho cuando:** login y logout de extremo a extremo en local; pruebas de CSRF, sesión caducada y
`sub` desconocido; ningún token llega al navegador.

### S05 · Núcleo multientidad — `hecho` — ficha ✔
Depende de: S04
Tablas `entidad`, `membresia`; `EntidadScoped`, filtro Hibernate, listener de verificación de
`entidad_id`, `ContextoEntidad` desde la sesión, selector y cambio de entidad, kit reutilizable de
pruebas de acceso cruzado y regla ArchUnit.
**Hecho cuando:** un usuario con dos entidades cambia de una a otra sin volver a entrar; las pruebas
de acceso cruzado del recurso de ejemplo devuelven `404`; una entidad JPA sin `EntidadScoped` rompe
la build.

### S06 · Auditoría, cifrado y errores — `hecho` — ficha ✔
Depende de: S05
Tabla `auditoria` y API interna `Auditor`; conversor JPA de cifrado AES-256-GCM con versión de clave y
HMAC para búsquedas; catálogo de códigos de error estables; logs estructurados sin datos personales.
**Hecho cuando:** un campo cifrado no se lee en claro en la BD; rotación de clave probada; la
auditoría registra quién, qué, cuándo y entidad.

### S07 · Ficheros y correo — `hecho` — ficha ✔
Depende de: S05
Interfaz `Almacen` con implementación S3/SeaweedFS, límites de tamaño y tipos, descarga controlada.
Correo con sendmail: plantillas HTML y texto, remitente con nombre de entidad, **outbox** con
reintentos y envío por lotes; tareas programadas con ShedLock.
**Hecho cuando:** subida y descarga probadas con SeaweedFS en Testcontainers; un correo de prueba llega a
Mailpit; un fallo SMTP se reintenta sin duplicar.

## E1 · Plataforma y entidades

### S08 · Alta y gestión de entidades (SuperAdmin) — `hecho` — ficha ✔
Depende de: S05, S06
CRUD de entidades por el SuperAdmin (rol `superadmin` de auth-server): tipo, datos, logotipo, colores,
IBAN, acreedor SEPA, inicio de ejercicio, estado (`PRUEBA`, `ACTIVA`, `SOLO_LECTURA`, `SUSPENDIDA`).
Al crear, se generan los perfiles base y los cargos predefinidos del tipo.
**Hecho cuando:** solo el SuperAdmin accede; `SUSPENDIDA` impide entrar a todos los miembros;
`SOLO_LECTURA` rechaza toda escritura con `409 entidad_solo_lectura`.

### S09 · Alta del Administrador e invitaciones — `hecho` — ficha ✔
Depende de: S07, S08
Accesos pendientes, invitación mediante `MachineAdminClient` (`role=hermano`, `allowExisting`),
vinculación en el primer login por correo verificado, reenvío y anulación de invitaciones; webhook de
eventos de usuario firmado (`user.blocked`, `user.deleted`…).
**Hecho cuando:** el SuperAdmin da de alta una entidad con su Administrador y este entra y ve solo su
entidad; una invitación no se puede aprovechar con otro correo.

### S10 · Configuración de la entidad — `hecho` — ficha ✔
Depende de: S08
El Administrador edita los datos de la entidad, logotipo y colores, y activa o desactiva módulos
opcionales (Reservas, Donativos, Facturación). El frontend aplica los colores y el logotipo.
**Hecho cuando:** un módulo desactivado desaparece del menú y su API responde `404`.

### S11 · Terminología, cargos y actos por tipo — `hecho` — ficha ✔
Depende de: S08
Catálogo por tipo de entidad: nombre de la sede, nombre del perfil de presidencia, cargos
predefinidos y actos propios (D-1: lista inicial editable). Servicio y pipe de terminología en el
frontend.
**Hecho cuando:** ninguna pantalla contiene «cuartel» o «casa hermandad» fijos (comprobación
automática); cambiar el tipo cambia los textos.

## E2 · Perfiles, permisos y accesos

### S12 · Perfiles y matriz de permisos — `hecho` — ficha ✔
Depende de: S08, S11
Perfiles base, cargos y perfiles personalizados; pantalla de matriz perfil × módulo × nivel;
permisos fijos del Administrador; permisos efectivos = máximo de los perfiles.
**Hecho cuando:** el Administrador crea un cargo, le da `VER` en Tesorería y quien lo tiene ve
Tesorería sin poder modificarla.

### S13 · Usuarios de la entidad — `hecho` — ficha ✔
Depende de: S09, S12
Dar acceso a un hermano del censo o a una persona sin ficha (otro Administrador), asignar varios
perfiles, retirar acceso, bloquear en la entidad y listado de usuarios con su estado de invitación.
**Hecho cuando:** retirar el acceso cierra la sesión de esa persona en esa entidad en el siguiente
request; un Administrador no puede quitarse a sí mismo el último perfil de Administrador.

### S14 · Aplicación de permisos — `hecho` — ficha ✔
Depende de: S12
`@RequierePermiso` y `@SoloSuperAdmin` en todos los endpoints, prueba de arquitectura que falla si
falta, `GET /api/yo` con permisos efectivos, guardas de ruta y directivas de visibilidad en Angular.
**Hecho cuando:** matriz de pruebas automáticas perfil × endpoint; ningún endpoint sin declaración.

## E3 · Censo de hermanos

### S15 · Ficha de hermano — `hecho` — ficha ✔
Depende de: S06, S14
Alta, edición y consulta: número de hermano, datos personales, DNI (validación de letra), contacto,
IBAN (validación ISO 13616). Datos sensibles cifrados. Dar acceso desde la ficha y vincular la ficha
con quien ya tiene acceso. La categoría de cuota pasa a S17. Búsqueda por nombre, número
y DNI (HMAC).
**Hecho cuando:** DNI e IBAN no se leen en claro en la BD; el número de hermano es único por entidad.

### S16 · Altas, bajas y antigüedad — `hecho`
Depende de: S15
Historial de altas y bajas con motivo, reingresos, cálculo de antigüedad acumulada, listado ordenado
por antigüedad, renumeración opcional por antigüedad.
**Hecho cuando:** un reingreso suma la antigüedad según la regla configurada por la entidad (decisión
por defecto: solo cuenta el periodo actual).

### S17 · Categorías, pagador y mandato SEPA — `hecho`
Depende de: S15
Categorías de cuota de la entidad y su campo en la ficha (desde S15); pagador (otro hermano activo, sin ciclos); mandato SEPA (referencia
única, fecha de firma, tipo CORE, estado) asociado a la cuenta del pagador.
**Hecho cuando:** no se puede crear un ciclo de pagadores; dar de baja a un pagador avisa de los
hermanos que dependen de él.

### S18 · Importación y exportación — `hecho`
Depende de: S17
Importación desde CSV o Excel con plantilla descargable, validación previa con informe de errores por
fila, confirmación y alta en una transacción; exportación a Excel con los datos que el permiso
permite.
**Hecho cuando:** un fichero con errores no importa nada y explica cada error; importar el mismo
fichero dos veces no duplica hermanos.

### S19 · Listados y búsqueda avanzada — `hecho` — ficha ✔
Depende de: S16
Filtros (estado, categoría, antigüedad, edad, con o sin acceso), listados en PDF y Excel, etiquetas.
**Hecho cuando:** la exportación queda auditada con quién la hizo y qué filtro usó.

## E4 · Portal del hermano

### S20 · Portal: inicio y mis datos — `hecho` — ficha ✔
Depende de: S13, S15
Inicio del portal con resumen (anuncios, próximos eventos, recibos pendientes), consulta de la propia
ficha y de los hermanos de los que es pagador; solicitud de cambio de datos a Secretaría.
**Hecho cuando:** un hermano no puede ver la ficha de otro que no paga él.

### S21 · Tablón de anuncios — `hecho` — ficha ✔
Depende de: S14, S07
Anuncios con texto enriquecido y adjuntos, destinatarios (todos o selección), fecha de caducidad y
aviso opcional por correo.
**Hecho cuando:** un anuncio dirigido a una selección no lo ve nadie más; el aviso usa el outbox.

### S22 · Calendario — `hecho` — ficha ✔
Depende de: S11, S14
Eventos con tipo de acto, fecha y hora, lugar y visibilidad (`TODOS` o `SOLO_CARGOS`); vistas de mes,
semana y lista; adaptable a móvil.
**Hecho cuando:** un evento `SOLO_CARGOS` no aparece a un hermano sin cargo.

### S23 · Documentos — `hecho` — ficha ✔
Depende de: S07, S14
Biblioteca de documentos por carpetas, visibilidad (cargos, todos o selección), versiones y
publicación en el portal.
**Hecho cuando:** la descarga comprueba permisos y queda auditada.

## E5 · Secretaría

### S24 · Convocatorias — `hecho` — ficha ✔
Depende de: S22, S07
Convocatorias de reuniones y asambleas: tipo, fecha, lugar, orden del día, destinatarios, envío por
correo, aparición en el calendario, asistencia y quórum.
**Hecho cuando:** reenviar una convocatoria no duplica el correo a quien ya la recibió.

### S25 · Actas — `hecho` — ficha ✔
Depende de: S24
Acta enlazada a su convocatoria, editor de texto enriquecido, estados `BORRADOR` → `APROBADA`
(inmutable), exportación a PDF con los datos y el logotipo de la entidad, libro de actas.
**Hecho cuando:** un acta aprobada no se puede modificar ni por API.

### S26 · Envíos con enlace seguro — `hecho` — ficha ✔
Depende de: S23, S25
Envío de actas y documentos a hermanos seleccionados mediante enlace con caducidad (token de 256 bits,
solo hash en BD), registro de envíos y de accesos, revocación del enlace.
**Hecho cuando:** un enlace caducado o revocado devuelve la misma respuesta que uno inexistente.

## E6 · Tesorería I: cuotas, recibos y remesas

### S27 · Cuotas ordinarias y generación de recibos — `hecho` — ficha ✔
Depende de: S17
Cuota anual por categoría y ejercicio, fraccionamiento (anual, semestral, trimestral o mensual) por
entidad y por hermano, generación de recibos mes a mes de forma idempotente, prorrateo opcional en altas.
**Hecho cuando:** generar dos veces el mismo periodo no duplica recibos.

### S28 · Cuotas extraordinarias — `hecho` — ficha ✔
Depende de: S27
Cuota extraordinaria con concepto, importe y selección de hermanos (o todos); genera recibos.
**Hecho cuando:** los recibos extraordinarios aparecen en la remesa junto con los ordinarios.

### S29 · Cobros manuales y estados — `hecho` — ficha ✔
Depende de: S27
Cobro en efectivo o transferencia, cobros parciales, anulación con motivo, recibo en PDF, listado de
pendientes y morosidad.
**Hecho cuando:** un recibo cobrado no se puede incluir en una remesa.

### S30 · Remesas SEPA (pain.008) — `hecho` — ficha ✔
Depende de: S29
Selección de recibos domiciliados, agrupación por pagador y mandato, secuencia FRST/RCUR, fecha de
cobro, generación del XML validado contra el XSD y descarga.
**Hecho cuando:** el XML valida contra el XSD oficial; el importe total cuadra con los recibos.

### S31 · Devoluciones — `hecho` — ficha ✔
Depende de: S30, D-2
Importación del fichero de devoluciones del banco, marcado de recibos devueltos con motivo, gastos de
devolución opcionales y nuevo intento de cobro.
**Hecho cuando:** importar dos veces el mismo fichero no cambia nada.

### S32 · Portal: mis recibos — `hecho` — ficha ✔
Depende de: S20, S29
El hermano ve sus recibos y los de los hermanos de los que es pagador, con su estado, y descarga el
PDF.
**Hecho cuando:** un pagador ve los recibos de sus dependientes y nadie más.

### Estabilización de E6 — `en revisión` — ficha ✔ (`docs/slices/E6-estabilizacion.md`)
Antes del primer cobro real: sin cobros dobles (cobro domiciliado, remesa descargada), rechazos del banco,
lectura segura del pain.002, errores 500 a 409/422, importes con punto en el móvil y estados de carga y
error. Migración `V28`.
**Hecho cuando:** suite completa verde y revisores sin hallazgos graves abiertos.

### Estabilización de E7 — `en revisión` — ficha ✔ (`docs/slices/E7-estabilizacion.md`)
Antes del primer cobro real: saldos y cierre que cuadran con cobros anteriores a la apertura de la cuenta,
remesas y devoluciones que llegan con su ejercicio cerrado, inicio de ejercicio fijo una vez usado,
comparativa acotada, justificantes de facturas protegidos e interfaz de tesorería más clara. Sin migración.
**Hecho cuando:** suite completa verde y revisores sin hallazgos graves abiertos.

### Estabilización de E8 — `en revisión` — ficha ✔ (`docs/slices/E8-estabilizacion.md`)
Reservas: límite de pendientes y de espacios/franjas con peticiones simultáneas, no aprobar lo vencido, archivado
o de un hermano de baja, cambio de hora, avisos que no tumban la resolución, «recibo por revisar» guardado y
portal más claro y accesible. Migración `V33`.
**Hecho cuando:** suite completa verde y revisores sin hallazgos graves abiertos.

### Estabilización de E9 — `en revisión` — ficha ✔ (`docs/slices/E9-estabilizacion.md`)
Suscripción antes del primer cobro real a las entidades: el mes de una entidad que queda fuera de la remesa queda
pendiente (no se pierde), la gracia del impago cuenta desde que se anota la devolución, los cambios de estado manuales
no se pisan con la revisión ni se deshacen al pagar, `activa_desde` desde el fin real de la prueba, tope explícito de
entidades, lecturas en bloque, avisos con el nombre de la entidad e interfaz más clara (errores por campo,
confirmaciones con verbo, aviso de solo lectura en todas las pantallas). Migración `V37`.
**Hecho cuando:** suite completa verde y revisores sin hallazgos graves abiertos.

### Estabilización de E10 — `en revisión` — ficha ✔ (`docs/slices/E10-estabilizacion.md`)
Donativos antes de los primeros certificados y del primer modelo 182: copiar datos del censo exige `CENSO:VER`, con
solo `VER` el NIF va enmascarado y los certificados exigen `EDITAR`, código postal del donante cifrado (provincia
aparte), ZIP con cuota propia y lectura en bloque, sin doble registro por doble envío, confirmación al cambiar un año
ya declarado, importes que no caben en el 182 como error de la revisión e interfaz más clara (errores por campo, foco,
plurales, confirmaciones con verbo, «Generar otra vez» en el historial). Migración `V40`.
**Hecho cuando:** suite completa verde y revisores sin hallazgos graves abiertos.

### S49 · Cobro por asistencia a actos — `hecho` — ficha ✔
Depende de: S24, S28
Pedido por el responsable (2026-12-21) para los hermanos a prueba, a los que Presidencia puede poner una cuota propia
(ya posible con una categoría de cuota) o cobrar solo lo que consumen. Un acto o convocatoria con precio por asistente
(por ejemplo, una comida) genera un recibo a cada hermano que asistió, a partir de la asistencia registrada. Antes de
la ficha hay que decidir cómo se confirma la asistencia (inscripción previa o lista del día), quién fija el precio y
si se aplica a todos los hermanos o solo a algunas categorías.

### S50 · Cuota de ingreso y plazos largos — `hecho` — ficha ✔
Depende de: S16, S28
Pedido por el responsable (2026-12-22): cobrar al hermano que ingresa una cuota especial (por ejemplo, «derecho de
propiedad») y poder pagarla en más de 12 meses.
- **Plazos largos:** la duración máxima del pago de una cuota extraordinaria (hoy, 12 plazos mensuales fijos) pasa a
  ser un parámetro de cada entidad, medido en meses. Hay que revisar también el límite de ejercicio (hoy solo el actual y los contiguos), para
  que quepan los recibos de años posteriores.
- **Cuota de ingreso:** la entidad fija nombre, importe y plazos por defecto; al dar de alta a un hermano se ofrece
  cobrársela y en cada caso se puede cambiar o no cobrar. Se apoya en las cuotas extraordinarias, sin otro tipo de
  recibo.
- **Frecuencia:** los plazos pueden ser mensuales, trimestrales, semestrales o anuales (las mismas opciones que la cuota
  ordinaria); la entidad fija una por defecto y se puede cambiar en cada caso.
- **Fecha del primer cobro:** se propone la de ingreso y se puede elegir otra para casos especiales.

Decidido por el responsable (2026-12-22): duración máxima de 12 meses al principio, que cada entidad puede subir hasta 60
(5 años), sea cual sea la frecuencia; si el
hermano causa baja, los plazos pendientes no se anulan solos (decide Tesorería); en un reingreso no se cobra otra vez
salvo que se marque a mano.

## E7 · Tesorería II: contabilidad y proveedores

### S33 · Ingresos y gastos — `hecho`
Depende de: S29
Movimientos por categorías y cuentas (caja, bancos), apuntes automáticos de cobros, saldos, cierre de
ejercicio (inmutable), diseño preparado para partida doble.
**Hecho cuando:** un ejercicio cerrado rechaza cualquier cambio.

### S34 · Proveedores y facturas recibidas — `hecho` — ficha ✔
Depende de: S33, S07
Proveedores, facturas con PDF, vencimiento, estado de pago y movimiento de gasto al pagar; aviso de
vencimientos.
**Hecho cuando:** una factura pagada genera exactamente un movimiento.

### S35 · Informes de tesorería — `hecho` — ficha ✔
Depende de: S33
Cuenta de ingresos y gastos, morosidad, comparativa entre ejercicios y exportación a Excel y PDF.

## E8 · Reservas

### S36 · Espacios y franjas — `hecho` — ficha ✔
Depende de: S10, S22
Espacios reservables de la entidad, franjas configurables (día, medio día, horas), coste opcional,
normas de uso.

### S37 · Solicitud y aprobación de reservas — `hecho` — ficha ✔
Depende de: S36, S29
Solicitud del hermano, comprobación de solapes, aprobación o rechazo con aviso por correo, recibo si
hay coste, aparición en el calendario como «ocupado».
**Hecho cuando:** dos solicitudes aprobadas no pueden solaparse, ni con peticiones simultáneas.

## E9 · Suscripción de Mananta

### S38 · Planes y periodo de prueba — `hecho` — ficha ✔
Depende de: S08
Planes por tramos de hermanos activos, periodo de prueba configurable, cálculo de la cuota mensual de
cada entidad y paso automático de `PRUEBA` a `ACTIVA`.

### S39 · Cobro mensual por remesa SEPA — `hecho` — ficha ✔
Depende de: S38, S30
Datos de acreedor de Mananta, mandato de cada entidad, generación mensual de la remesa de Mananta
reutilizando el generador SEPA, registro de cobros y devoluciones. Decidido (2026-12-22): importe del plan con IVA
incluido y sin prorrateo; se cobra desde el primer mes que empieza en `activa_desde` o después.

### S40 · Impago y suspensión — `hecho` — ficha ✔
Depende de: S39
Avisos al Administrador, periodo de gracia configurable, paso a `SOLO_LECTURA`, suspensión total por
decisión del SuperAdmin y reactivación al pagar. Los datos nunca se borran.

## E10 · Donativos

### S41 · Donativos y certificados — `hecho` — ficha ✔
Depende de: S33
Módulo activable: donantes (hermanos o terceros, con NIF), donativos, certificado anual en PDF.

### S42 · Modelo 182 — `hecho` — ficha ✔
Depende de: S41
Generación del fichero del modelo 182 en el formato de la AEAT vigente, con validaciones previas.

## E11 · Facturación emitida

### S43 · Facturas a terceros con VeriFactu — `hecho` (apagado) — ficha ✔
Depende de: S33, S41
Facturas completas, simplificadas y rectificativas con registros encadenados, envío a la AEAT, QR y declaración
responsable. **Apagado en toda la aplicación** por decisión del responsable (2026-12-23): encenderlo exige certificado,
datos del productor y ensayo contra la AEAT (`docs/verifactu.md`).

### S51 · Factura electrónica entre empresas — `pendiente`
Depende de: S43
Facturas estructuradas a empresas y profesionales (Ley 18/2022, RD 238/2026 y Orden HAC/1028/2026), con el mismo
calendario que VeriFactu (6-10-2028 para la mayoría). Requiere refinar: formato, solución pública de facturación y
estados de pago. Solo hace falta si alguna entidad factura a empresas.

## ET · Transversales

### S44 · RGPD — `hecho` — ficha ✔
Depende de: S15
Exportación de los datos de un hermano, supresión o anonimización (respetando las obligaciones
contables), registro de actividades de tratamiento, política de retención y textos legales.

### S45 · Despliegue en VPS — `pendiente` — v1
Depende de: S04, D-3
Compose de producción con Nginx y TLS, migraciones en el arranque, copias de seguridad diarias de
PostgreSQL y SeaweedFS fuera del VPS con restauración probada, monitorización básica y guía de operación.

### S46 · PWA instalable — `pendiente`
Depende de: S02
Manifest, iconos, service worker (sin cachear datos personales) e instalación en la pantalla de inicio.

### S47 · Suscripción iCal — `pendiente`
Depende de: S22
URL personal secreta y revocable con los eventos visibles para el hermano.

### S48 · Preparación para AWS — `pendiente`
Depende de: S45
Infraestructura como código (Terraform o CDK) para ECR, ECS, RDS, S3, ALB y WAF, y guía de migración
desde el VPS.
