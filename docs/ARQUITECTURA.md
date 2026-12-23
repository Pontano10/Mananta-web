# Mananta web — Arquitectura

## 1. Vista general

```
 Navegador (Angular, PWA)
        │  cookie de sesión HttpOnly + CSRF   (mismo origen)
        ▼
 ┌──────────────────────────────┐     OIDC (código + PKCE)     ┌──────────────────────────┐
 │ mananta-backend (Spring Boot)│ ───────────────────────────► │ auth-server (Pontano10)  │
 │  · BFF: login, sesión        │ ◄─────────────────────────── │  identidad, MFA,         │
 │  · API REST /api/**          │   API de máquina (invitar,   │  recuperación, invitación│
 │  · reglas de negocio         │   bloquear) y webhooks       └──────────────────────────┘
 └─────┬──────────┬─────────┬───┘
       │          │         │ SMTP (sendmail)
       ▼          ▼         ▼
  PostgreSQL 18  SeaweedFS/S3  Buzón común de Mananta
  (datos, sesión, (ficheros)
   outbox)
```

- **Un único backend** sirve el BFF y la API. El frontend se sirve desde el mismo origen (Nginx delante
  en producción), así la cookie de sesión es `SameSite=Lax`, `HttpOnly` y `Secure`, sin CORS.
- **Sin estado en memoria:** la sesión vive en PostgreSQL (Spring Session JDBC). Se pueden levantar
  varias instancias detrás de un balanceador.

## 2. Repositorio

```
mananta-web/
├── backend/                 Spring Boot 4.1.x, Java 25, Maven Wrapper
│   └── src/main/java/es/mananta/
│       ├── comun/           seguridad, contexto de entidad, auditoría, cifrado, errores, outbox, PDF, SEPA (generador pain.008 compartido)
│       ├── plataforma/      SuperAdmin: entidades, planes, estados
│       ├── entidad/         configuración de la entidad, terminología por tipo
│       ├── acceso/          usuarios, membresías, perfiles, matriz de permisos, invitaciones
│       ├── censo/           hermanos, altas/bajas, pagador, mandatos, importación, listados
│       ├── tablon/  calendario/  documentos/  secretaria/
│       ├── tesoreria/       cuotas, recibos, cobros, remesas SEPA, devoluciones, ingresos/gastos, proveedores
│       ├── suscripcion/     planes por tramos, plan de cada entidad, fin automático de la prueba (S38), cobro mensual por remesa SEPA (S39), impagos (S40)
│       ├── reservas/        espacios, franjas y solicitudes (S36–S37)
│       ├── donativos/       donantes, donativos y certificado anual (S41)
│       ├── facturacion/
├── frontend/                Angular 22, PWA
├── deploy/
│   ├── dev/compose.yaml     PostgreSQL 18, SeaweedFS, Mailpit, auth-server
│   └── vps/compose.yaml     producción en VPS
├── config/auth-server/      configuración importable de la aplicación MANANTA en auth-server
└── docs/
```

El paquete raíz `es.mananta` es provisional (ver `docs/plan/decisiones-por-defecto.md`).

## 3. Identidad con auth-server (ADR-0001, ADR-0002)

- En auth-server existe la **aplicación `MANANTA`** con:
  - un **cliente web confidencial** (`mananta-web`): código de autorización + PKCE, `openid profile
    email offline_access`, redirección exacta, Back-Channel Logout hacia Mananta;
  - un **cliente de máquina** (`mananta-maquina`): `client_credentials` con `users.read`,
    `users.invite`, `users.block`, `users.sessions.revoke`;
  - los roles `superadmin` (SuperAdmin de Mananta, asignado a mano en auth-server) y `hermano`
    (acceso genérico a la aplicación, se da por invitación);
  - el webhook de eventos de usuario (`user.blocked`, `user.unblocked`, `user.deleted`,
    `user.email_changed`) apuntando a `/api/integracion/auth/eventos` (firmado).
- **auth-server solo gestiona la identidad** (cuenta, contraseña, MFA, recuperación, invitación).
  **Mananta gestiona a qué entidades pertenece cada persona y sus perfiles en cada una.** Motivos:
  respuesta 6 de PREGUNTAS.md; los roles de auth-server valen en todas las entidades a la vez; y
  auth-server limita a 200 los grupos por aplicación (`MachineAdminService.MAX_GROUPS_PER_APP`), un
  techo que Mananta podría superar.
- **Librerías:** `es.construk.security:auth-rs-lib` (validación de tokens, `MachineAdminClient`) y
  `es.construk.sendmail:sendmail-spring-boot4-starter`, desde Maven Central. Si los repositorios de
  `Pontano10` se separan de los publicados, se publicarán desde allí (GitHub Packages) cambiando solo
  la versión y el repositorio en el POM.

### Flujo de acceso de una persona

1. El Administrador marca en el censo «dar acceso» a un hermano con correo y elige sus perfiles.
2. Mananta guarda un **acceso pendiente** (entidad, ficha de hermano, perfiles, correo) y llama a
   `POST /provision/apps/MANANTA/invitations` con `role=hermano` y `allowExisting=true`.
3. La persona acepta la invitación en auth-server (crea su cuenta o acepta con la que ya tenía).
4. En su primer login en Mananta, el BFF recibe `sub` y el `email` verificado; Mananta vincula el
   `sub` a los accesos pendientes con ese correo y crea las **membresías**.
5. Si la persona tiene varias entidades, Mananta le muestra el **selector de entidad**; el cambio de
   entidad no requiere volver a entrar.

**Vínculo con la ficha (S15):** la invitación hecha desde la ficha (`POST /api/censo/hermanos/{id}/acceso`)
lleva `hermano_id`, y al aceptarla la membresía queda vinculada a esa ficha. A quien ya entra se le
vincula con `PUT …/acceso` y se desvincula con `DELETE …/acceso` (la persona conserva su acceso).
`membresia` y `acceso_pendiente` apuntan a `hermano (entidad_id, id)` con clave foránea compuesta, así
que la base impide vincular una ficha de otra entidad; un índice único deja un solo acceso vigente por
ficha. El censo llama a `UsuariosEntidadService` (censo → acceso, nunca al revés).

**Bajas (S16):** dar de baja una ficha llama a `UsuariosEntidadService.retirarPorBaja`, que retira el
acceso vinculado con las reglas de «retirar» y anula sus invitaciones, en la misma transacción. La regla
de antigüedad vive en `entidad`; al cambiarla se publica `ReglaAntiguedadCambiada` (síncrono, en la
transacción) y el censo recalcula `hermano.fecha_antiguedad`, sin que `entidad` dependa de `censo`.

**Implementación (S09):**

- `acceso_pendiente` (V8, `EntidadScoped`) guarda correo normalizado, perfiles (códigos), estado
  (`PENDIENTE`, `ACEPTADO`, `ANULADO`, `CADUCADO`, a los 7 días, como el enlace de auth-server) y hace de outbox: `operacion`
  (`INVITAR` o `ANULAR`) la ejecuta `EnvioInvitaciones` justo al confirmar la transacción y, si
  falla, con reintentos (429 con `Retry-After`, 5xx y red; espera de 30 s ×2 hasta 1 h, 10 intentos).
  Un rechazo definitivo deja la invitación como fallida con el código de auth-server.
- `ClienteMaquinaAuth` llama a `/provision/apps/MANANTA/**` con el cliente `mananta-maquina`
  (`client_credentials`, un token por scope). Siempre `role=hermano` y `allowExisting=true`.
- La vinculación (`InvitacionService.vincular`) corre en el login, en `UsuarioOidcService`, solo con
  `email_verified=true`: crea la membresía si no la hay y añade los perfiles (`membresia_perfil`).
- SuperAdmin: `GET|POST /api/plataforma/entidades/{id}/invitaciones`, `POST …/{inv}/reenviar` y
  `DELETE …/{inv}` (anular). Límite: 30 invitaciones por hora y persona (`429 demasiadas_peticiones`).
- Webhook `POST /api/integracion/auth/eventos` (público, sin CSRF): firma HMAC con ventana de 5 min,
  idempotencia por `id` (`evento_auth`) y orden por `timeMs` por persona y tipo de cambio
  (`evento_auth_ultimo`). Los bloqueos se guardan por ámbito en `usuario` (`bloqueo_auth_cuenta`,
  `bloqueo_auth_app`); `estado` es `BLOQUEADO` mientras quede alguno, y el filtro de contexto cierra
  la sesión en la siguiente petición. `user.deleted` borra correo y nombre y da de baja las
  membresías; `user.email_changed` consulta el correo nuevo en la API de máquina (si falla, `503`
  para que auth-server reintente).

### Entidad activa

- Se guarda en la **sesión del servidor**, tras comprobar que existe una membresía activa del usuario
  en esa entidad y que la entidad no está `SUSPENDIDA`.
- Cada petición reconstruye el `ContextoEntidad` (entidad, usuario, permisos efectivos) desde la
  sesión. Ningún endpoint acepta `entidadId` del navegador para decidir qué datos ve.

**Implementación (S05):**

- `acceso.FiltroContextoEntidad` (añadido a la cadena con un `AjusteSeguridad`, tras la autorización)
  lee el atributo de sesión `mananta.entidadActiva` y lo vuelve a validar en cada petición:
  persona bloqueada → sesión cerrada y `401`; sin entidad activa y **una sola** entidad posible →
  se activa sola; membresía retirada → la sesión se queda sin entidad activa; entidad `SUSPENDIDA`
  → `403 entidad_suspendida` (salvo `/api/yo`, `/api/yo/entidad-activa` y `/api/salir`); entidad
  `SOLO_LECTURA` → toda petición que escribe (`POST`, `PUT`, `PATCH`, `DELETE`) responde
  `409 entidad_solo_lectura`, con las mismas excepciones (S08). Las rutas `/api/plataforma/**` no
  usan la entidad activa: su estado no les afecta y se atienden sin ella.
- `comun.multientidad.ContextoEntidad` guarda el contexto en un `ThreadLocal` durante la petición.
  Solo ese filtro puede abrirlo (regla ArchUnit). Las tareas usan `ejecutarPara(entidadId, …)` o
  `ejecutarComoPlataforma(motivo, …)`, que se registra en el log `es.mananta.seguridad`.
- Un endpoint de negocio sin entidad activa responde `409 sin_entidad_activa`
  (`ContextoEntidad.entidadActivaObligatoria()`); la SPA lleva entonces a elegir entidad.

| Ruta | Qué hace |
|---|---|
| `GET /api/yo` | Añade `entidades` (id, nombre, tipo; solo las no suspendidas con membresía activa) y `entidadActiva`. |
| `PUT /api/yo/entidad-activa` | Con CSRF. `{entidadId}`: sin membresía activa → `404`; suspendida → `403 entidad_suspendida`; si no, rota el identificador de sesión y devuelve el nuevo `Yo`. |

### Sesión del BFF (S04)

| Ruta | Qué hace |
|---|---|
| `GET /oauth2/authorization/auth` | Inicia el login: redirige a auth-server con código + PKCE (S256), `state` y `nonce`. |
| `GET /login/oauth2/code/auth` | Callback: canjea el código, valida el ID token, lee UserInfo, crea o actualiza el `usuario` (por `sub`), rota el identificador de sesión y vuelve a `/`. |
| `GET /api/yo` | Persona con sesión (`usuario`, `superAdmin`, y desde S05 entidad activa y permisos). Nunca tokens. |
| `POST /api/salir` | Con token CSRF. Cierra la sesión local y responde `{"url": …}` con el `end_session_endpoint` de auth-server (`id_token_hint`, `post_logout_redirect_uri`); la SPA navega a esa dirección. |
| `POST /api/integracion/auth/backchannel-logout` | Público y sin CSRF: valida el `logout_token` (firma, `typ=logout+jwt`, `iss`, `aud`, tiempos, evento, `jti` no repetido, `sub`) y cierra las sesiones de ese `sub`/`sid`. 400 si no es válido. |

- **Sesión:** Spring Session JDBC (tablas `spring_session*`, migración V2), 8 h desde la última
  petición. Cookie `MANANTA_SESION` `HttpOnly`, `Secure` (salvo `dev`), `SameSite=Lax`, ruta `/`
  (`comun.seguridad.SesionConfig`). Los tokens de auth-server viven en la sesión (PostgreSQL).
- **CSRF:** cookie `XSRF-TOKEN` legible por Angular, emitida en cada respuesta; cabecera
  `X-XSRF-TOKEN` obligatoria en métodos no seguros (error `csrf_invalido`).
- **Registro OIDC perezoso:** el discovery de auth-server se hace en el primer login, no al arrancar.
- **SuperAdmin:** rol `ROLE_MANANTA_superadmin` del claim `roles` de UserInfo, leído al entrar (un
  cambio de rol se aplica en el siguiente login). Dos barreras (S08): `/api/plataforma/**` exige el
  rol en la cadena de seguridad y cada controlador de `plataforma` lleva `@SoloSuperAdmin`
  (`@PreAuthorize`, comprobado por ArchUnit). Lo que el SuperAdmin hace sobre los datos de una
  entidad (perfiles, logotipo, auditoría) va dentro de `ContextoEntidad.ejecutarPara(entidad, …)`.
- **Módulos:** la cadena de seguridad la monta `comun` y cada módulo la amplía con un
  `AjusteSeguridad` (el login lo aporta `acceso`), para que `comun` no dependa de ningún dominio.

## 4. Multientidad en datos (ADR-0003)

- Toda tabla de negocio tiene `entidad_id UUID NOT NULL` con clave foránea e índice compuesto
  `(entidad_id, …)`.
- Las entidades JPA de negocio extienden `EntidadScoped`. Un **filtro de Hibernate** activado en cada
  petición añade `entidad_id = :activa` a todas las consultas, y un listener rellena y verifica
  `entidad_id` al insertar o actualizar (si no coincide, error y auditoría).
  - El filtro `filtroEntidad` se activa solo en **todas** las sesiones de Hibernate
    (`autoEnabled`), también en las cargas por clave (`applyToLoadByKey`, así `findById` de otra
    entidad devuelve vacío). Sus parámetros se resuelven en cada consulta desde `ContextoEntidad`;
    sin contexto se filtra por un UUID que no existe, así que no se devuelve nada.
  - `EscuchaEntidadScoped` rellena `entidad_id` al insertar y comprueba que coincide al cargar,
    actualizar y borrar; si no, `AccesoCruzadoException` → `404 no_encontrado` y aviso en el log
    `es.mananta.seguridad`. Cubre también las consultas nativas, que el filtro no ve.
  - Tablas de plataforma sin `EntidadScoped` (lista blanca de ArchUnit): `entidad`, `usuario`,
    `membresia`.
- Las consultas nativas solo se permiten en repositorios marcados y revisados, con prueba de acceso
  cruzado propia.
- **Pruebas de acceso cruzado** reutilizables: para cada recurso, un usuario de la entidad A intenta
  leer, listar, modificar y borrar datos de B por ID; la respuesta debe ser `404` (no revelar que
  existe). Kit: `backend/src/test/java/es/mananta/PruebaAccesoCruzado.java`
  (`comprobarInaccesibleDesdeB`, `comprobarListadoDeBSinIds`); ejemplo en `NotaAccesoCruzadoIT`.
- Prueba de arquitectura (ArchUnit): toda `@Entity` de los paquetes de negocio extiende
  `EntidadScoped` o está en la lista blanca de tablas de plataforma.

## 5. Permisos (ADR-0004)

```
perfil (id, entidad_id, codigo, nombre, tipo: BASE | CARGO | PERSONALIZADO, editable)
permiso_perfil (entidad_id, perfil_id, modulo, nivel: VER | EDITAR; sin fila = NINGUNO)
membresia (id, entidad_id, usuario_id, hermano_id?, estado, desde, hasta)
membresia_perfil (membresia_id, perfil_id)
```

- S08 crea la tabla `perfil` (más `orden`) y, al dar de alta una entidad, sus cinco perfiles `BASE`
  y los `CARGO` del tipo (catálogo en `acceso.CatalogoPerfiles`). S12 añade `permiso_perfil` (V11),
  los perfiles `PERSONALIZADO` (`/api/entidad/perfiles-personalizados`) y la matriz
  (`acceso.MatrizPermisosService`, `GET /api/entidad/permisos` con `ACCESOS:VER`, `PUT
  /api/entidad/permisos/{perfilId}` con `ACCESOS:EDITAR`, auditado). La matriz inicial de los perfiles
  base está en `CatalogoPerfiles.permisosIniciales`; cargos y personalizados empiezan sin permisos.
- Permiso efectivo de un módulo = máximo nivel entre los perfiles de la membresía.
- **Administrador:** siempre `EDITAR` en Configuración y Accesos; el resto según su matriz.
- **Hermano:** acceso al portal; solo ve lo suyo y lo publicado para él.
- Backend: `@RequierePermiso(modulo = TESORERIA, nivel = EDITAR)` en cada endpoint; `@SoloSuperAdmin`
  para la plataforma. Frontend: menú y botones según los permisos que devuelve `GET /api/yo`.
- **Declaración obligatoria (S14):** todo endpoint lleva exactamente una de cuatro anotaciones, en el
  método o en su clase (la del método manda):

  | Anotación | Quién entra | Ejemplos |
  |---|---|---|
  | `@RequierePermiso(modulo, nivel)` | quien tenga ese nivel en la entidad activa | casi todo |
  | `@SoloSuperAdmin` | el SuperAdmin de Mananta | `/api/plataforma/**` |
  | `@SoloSesion(motivo)` | cualquiera que haya entrado | `/api/yo`, logotipo de la entidad |
  | `@SinSesion(motivo)` | sin sesión; lo protege otra cosa (firma) | webhook y *logout* de auth-server |

  Tres barreras: `ArquitecturaTest.ENDPOINTS_DECLARAN_PERMISO` rompe la build si falta o sobra una
  declaración; `InterceptorPermisos` cierra por defecto (ruta `/api/**` sin declaración → `403
  sin_permiso`, auditado), y `PermisosPorEndpointIT` recorre todas las rutas registradas y comprueba
  nivel exacto, otro módulo, sin entidad activa (`409`), SuperAdmin, sesión y los perfiles base. Las
  rutas de `@SinSesion` tienen que coincidir con `LoginConfig.RUTAS_SIN_SESION` (`permitAll`).
  **Endpoint nuevo:** basta con anotarlo; la prueba automática lo cubre sin tocarla.
- **Frontend (S14):** `permisoGuard`, `moduloGuard` y `superAdminGuard` registran lo que exigen
  (`requisitoDeGuarda`); `rutas-protegidas.spec.ts` falla si una pantalla de gestión no tiene guarda o
  si el menú pide algo distinto que la ruta. Un `403 sin_permiso` recarga `/api/yo` antes de ir a
  «sin permiso», para que el menú y los botones reflejen la matriz nueva.
- **Desde S10:** `comun.seguridad.RequierePermiso` lo aplica `InterceptorPermisos` (sin entidad activa
  → `409 sin_entidad_activa`; sin permiso → `403 sin_permiso`, auditado). `FiltroContextoEntidad`
  calcula los permisos efectivos en cada petición con `MembresiaService.permisosEfectivos`: los fijos
  del Administrador (`CONFIGURACION:EDITAR`, `ACCESOS:EDITAR`) más el máximo de la matriz entre sus
  perfiles (S12). Sin caché: un cambio de la matriz vale desde la siguiente petición.
- **Módulos opcionales (S10):** Reservas, Donativos y Facturación (`entidad.api.ModuloOpcional`), en
  `entidad_modulo` (`EntidadScoped`; sin fila = desactivado, como empieza toda entidad).
  Además del módulo activo, el menú y la ruta piden `MODULO:VER` (S12).
  `entidad.InterceptorModulos` responde `404 no_encontrado` en toda la API del módulo desactivado
  (`/api/reservas/**`, `/api/donativos/**`, `/api/facturacion/**`) antes de mirar permisos, para no
  revelar que existe. `GET /api/yo` devuelve `modulos` y el menú y las rutas los respetan.
- **Reservas: espacios y franjas (S36):** `reservas.EspaciosService` con `JdbcClient` sobre `espacio` y
  `franja_espacio` (FK compuesta `(entidad_id, espacio_id)` con borrado en cascada; cada consulta filtra por la
  entidad activa y una franja se busca siempre dentro de su espacio). Días de la semana como máscara (lunes = 1 …
  domingo = 64); horas en tramos de 15 minutos sin cruzar la medianoche; coste `NUMERIC(12,2)` opcional (en
  `HORAS`, por hora). Versión optimista (`409 conflicto`) y límites de 50 espacios por entidad (alta serializada
  con `FOR NO KEY UPDATE` sobre la entidad) y 20 franjas por espacio (bloqueo del espacio).
- **Reservas: solicitudes (S37):** `reservas.ReservasService` sobre `reserva`, con copia de la franja (nombre,
  horas e importe) al pedir e instantes `inicio`/`fin` en `timestamptz` calculados en `Europe/Madrid`. El portal va
  bajo `/api/reservas/portal/**` (`@SoloSesion`, ficha de la sesión) para que el módulo apagado dé `404` también
  allí. Solapes: bloqueo de transacción por espacio (`pg_advisory_xact_lock`) al pedir y al aprobar, y además la
  restricción de exclusión `ex_reserva_aprobada_solape` (`btree_gist`, `tstzrange(inicio, fin)`) sobre las
  aprobadas, que se traduce a `409 ocupado`. Al aprobar, Tesorería emite el recibo (`tesoreria.RecibosReservaService`,
  tipo `RESERVA`, categoría de sistema `RESERVAS`) y el calendario crea un evento gestionado de origen `RESERVA`
  (no editable desde el calendario: `409 gestionado_por_reserva`); al cancelar se retira y el recibo se anula si
  aún se puede (si no, `recibo_por_revisar`, `V33`). Estabilización E8: bloqueo por hermano antes del de espacio
  para el límite de pendientes (siempre en ese orden: sin interbloqueos), bloqueos consultivos propios para altas
  de espacios y borrados (no se bloquea la fila `entidad`, de otro módulo), choque detectado por SQLState `23P01`, y
  el aviso por correo se valida antes de encolarlo para que nunca deshaga la resolución.
- **Donativos (S41):** `donativos` con `JdbcClient` sobre `donante`, `donativo` y `donativos_configuracion` (`V38`).
  NIF y domicilio del donante cifrados (AES-GCM) con huella `nif-donante` única por entidad; un hermano es donante una
  vez (sus datos se copian de la ficha con `censo.ContactosCensoService.datosFiscales`). Un donativo dinerario pide a
  Tesorería su apunte (`tesoreria.DonativosLibroService`: ingreso de origen `DONATIVO`, categoría de sistema
  `DONATIVOS`, cuenta de efectivo o de banco según el medio; índice único por donativo) y al anularlo, su
  rectificación negativa con fecha de hoy. La categoría de sistema adopta la «Donativos» inicial si ya existía
  (migración y `asegurarIniciales`). El certificado es por año natural, en PDF con `comun.pdf.DocumentoPdf` (o todos
  en un ZIP, hasta 2.000), con el texto según el régimen de la entidad (`IGLESIA_CATOLICA`, `LEY_49_2002` o
  `NO_ACOGIDA`, que da un justificante sin mención fiscal); exige el CIF de la entidad, se audita y se limita a 10
  descargas por minuto y usuario (el ZIP, además, a 2 por minuto y entidad). Desde E10: el código postal del donante
  va cifrado y la provincia aparte (`V40`; los anteriores se cifran al arrancar con
  `DonantesService.cifrarCodigosPostalesAntiguos`); buscar hermanos y copiar sus datos exige también `CENSO:VER`; con
  solo `VER` la ficha va enmascarada y los certificados exigen `EDITAR`; un donativo igual del mismo usuario en 30 s
  es un doble envío (`409 donativo_duplicado`, con bloqueo de la fila del donante) y tocar un año con
  `modelo182_generacion` exige confirmar (`409 anio_declarado`).
- **Facturación con VeriFactu (S43, `V43`):** paquete `facturacion`, apagado con `mananta.facturacion.habilitada`
  (`ModuloService.disponibles()` lo oculta en todas las entidades; `ClienteAeat` y `EnvioRegistros` ni se crean).
  `LibroRegistros.abrir` bloquea la fila `factura_cadena` de la entidad: numeración, hora y huella anterior salen de
  ahí, así que emitir a la vez no rompe la cadena. `RegistroXml` genera el XML del registro, que se guarda cifrado y se
  envía tal cual; `HuellaRegistro` usa los mismos textos. `EnvioRegistros` (ShedLock) envía fuera de transacción, hasta
  1.000 por lote. Los *triggers* de `V43` hacen inalterables factura, líneas y registros. `entorno` separa ensayos y
  producción (numeración y cadena propias). Las pruebas validan con los XSD de la AEAT (`src/test/resources/aeat`).
- **Modelo 182 (S42):** `donativos.FicheroModelo182` (sin dependencias, probado de forma unitaria) escribe el diseño
  de registro de la AEAT: ISO-8859-1, registros de 250 posiciones con CR LF, tipo 1 (declarante) y un tipo 2 por
  donante y tipo de donativo; también calcula porcentaje y recurrencia. `Modelo182Service` reúne en una consulta lo
  donado por cada donante en el año y los dos anteriores, valida (régimen, CIF, contacto, CP/provincia, NIF; avisos de
  año en curso, menores de 14 con `censo.ContactosCensoService.fechasNacimiento` y naturaleza) y genera el fichero
  solo sin errores (`422 modelo182_con_errores`), con `DONATIVOS:EDITAR`, 10 por minuto. El fichero no se guarda:
  `modelo182_generacion` (`V39`) solo guarda justificante, tipo, totales y su SHA-256; contacto y teléfono del
  declarante van en `donativos_configuracion`.
- **Usuarios de la entidad (S13):** `acceso.UsuariosEntidadService` sobre `membresia` (tabla de
  plataforma: cada consulta filtra por la entidad activa de forma explícita; otra entidad → `404`).
  Estados: `ACTIVA`, `BLOQUEADA` (no entra, conserva perfiles) y `BAJA` (acceso retirado, sin
  perfiles, historial). El filtro de contexto solo admite `ACTIVA`, así que bloquear o retirar quita la
  entidad en la siguiente petición. Índice único `uq_membresia_vigente` sobre `ACTIVA` y `BLOQUEADA`:
  la vinculación de una invitación no crea otra membresía a una persona bloqueada (anula el acceso
  pendiente). Reglas: siempre un Administrador activo (las membresías de los Administradores se
  bloquean con `FOR UPDATE` antes de comprobarlo), nadie se bloquea, se retira ni se quita
  Administrador a sí mismo, y solo un Administrador da o quita ese perfil o actúa sobre otro
  Administrador, aunque la matriz dé `ACCESOS:EDITAR` a otros perfiles. Invitaciones desde la entidad
  en `/api/entidad/invitaciones` con la mecánica de S09. Bloquear o retirar no toca auth-server.
- **Terminología, cargos y actos (S11):** los cargos son perfiles `CARGO` (`acceso.PerfilService`,
  `/api/entidad/cargos`) y los actos propios, la tabla `tipo_acto` del módulo `calendario`
  (`TiposActoService`, `/api/entidad/actos`). Sus valores iniciales están en `CatalogoPerfiles` y
  `CatalogoActos` y se crean en el alta de la entidad (`plataforma.GestionEntidades`). Los textos que
  dependen del tipo («cuartel», «Cofrade Mayor»…) solo están en `es.json` bajo `termino.*`; la SPA los
  resuelve con `TerminologiaService` y el *pipe* `termino` a partir del tipo y de
  `entidadActiva.nombreSede` de `GET /api/yo`. `frontend/scripts/comprobar-terminos.mjs` (en `npm run
  lint`) falla si una plantilla o una traducción genérica los lleva escritos.

## 6. Ficheros, correo y tareas

- **Ficheros (S07, `comun.ficheros`):** `ServicioFicheros` sobre la interfaz `Almacen` (S3 con AWS SDK
  v2: SeaweedFS en el VPS, S3 en AWS). Claves `entidades/{entidadId}/{modulo}/{uuid}`; nunca el nombre
  original en la clave. Tabla `fichero` (`EntidadScoped`) con nombre, tipo, tamaño, SHA-256 y quién lo
  subió. Cada módulo declara su `PoliticaFicheros` (tamaño máximo y tipos de `TipoFichero`: PDF, PNG,
  JPEG, WEBP, DOCX, XLSX, CSV; nunca HTML, SVG ni ejecutables); el tipo se decide por el contenido y
  debe coincidir con la extensión (`422 tipo_fichero_no_permitido`, `413 fichero_demasiado_grande`).
  Un fichero de otra entidad **o de otro módulo** responde `404`. Descarga a través del backend
  (`DescargaFichero.comoAdjunto`: `attachment`, `nosniff`, CSP `sandbox`, `no-store`) o con URL
  prefirmada de vida corta (máx. 5 min). El bucket es privado.
- **Importación y exportación del censo (S18, `censo`):** el fichero no se guarda: se valida en
  memoria (5 MB, 5.000 filas) y al confirmar se vuelve a enviar con su huella SHA-256. `.xlsx` con
  `fastexcel-reader` (*streaming*, sin DTD ni entidades externas) tras recorrer el ZIP con
  `commons-compress` contando los bytes reales (máx. 50 MB y relación ≤ 100); `.csv` en UTF-8 o
  Windows-1252 con `;` o `,`. La importación es una transacción con `pg_try_advisory_xact_lock` por
  entidad. La exportación se escribe con `fastexcel` (solo texto, números y fechas, nunca fórmulas).
- **Filtros y listados del censo (S19):** `FiltroCenso` (búsqueda, estado, categoría, antigüedad, edad,
  acceso, orden) se traduce a una única `Specification` JPA (`EspecificacionCenso`) que usan la lista,
  el Excel, el listado PDF, las etiquetas y el recuento, siempre bajo el filtro común de entidad. La
  edad se convierte en un intervalo de fechas de nacimiento; la antigüedad usa `age()` de PostgreSQL
  sobre `fecha_antiguedad` hasta la baja o hoy (cuenta los años como `java.time.Period`). El filtro de
  acceso pide a `UsuariosEntidadService` las fichas con acceso o invitación (censo → acceso). Los PDF
  salen de `comun.pdf` (Apache PDFBox, fuente estándar Helvetica; lo que no admite se escribe «?»):
  `TablaPdf` (cabecera, columnas con peso, celdas en varias líneas, «Página X de Y») y `EtiquetasPdf`
  (A4 de 3 × 8, 70 × 37 mm, posición inicial). Límite de 5.000 filas y 10 exportaciones por minuto y
  persona (contadas en la auditoría); cada una queda en `censo.exportar` con formato, filtros y filas.
- **Portal del hermano (S20, `censo`):** «solo lo mío» por registro. La ficha de la persona sale de su
  membresía activa en la entidad activa (`MembresiaService.hermanoDeLaSesion()` → `FichaDeLaSesion`),
  nunca de un id del navegador; de otros hermanos solo ve a los **activos de los que es pagador**
  (`pagador_id = yo`), con datos reducidos, y cualquier otro id responde `404 no_encontrado`. Los
  endpoints `/api/portal/**` llevan `@SoloSesion` (no dependen de la matriz: el portal es de cada
  hermano); sin ficha vinculada, `404 sin_ficha`. DNI e IBAN siempre con sus 4 últimos caracteres. Las
  **solicitudes de cambio** (`solicitud_cambio_datos`, V16) guardan solo los campos propuestos (teléfono
  y dirección cifrados); una pendiente por hermano (índice único parcial); Secretaría las aplica o
  rechaza con `CENSO:EDITAR` bloqueando la fila (`SELECT … FOR UPDATE`), así que la segunda resolución
  da `409 solicitud_resuelta` y solo sale un correo (outbox) a quien la pidió.
- **Tablón de anuncios (S21, `tablon`):** `anuncio`, `anuncio_destinatario` (perfil **o** hermano) y
  `anuncio_adjunto` (V17), con claves compuestas `(entidad_id, id)` hacia `perfil`, `hermano` y
  `fichero` para que un destinatario o un adjunto nunca sea de otra entidad. Qué anuncios ve una
  persona se decide en la consulta (`AnuncioRepository.visiblesPara`): publicados, no caducados (día en
  Europe/Madrid) y dirigidos a todos, a su ficha (`MembresiaService.hermanoDeLaSesion()`) o a alguno de
  sus perfiles (`MembresiaService.perfilesDeLaSesion()`), todo de la sesión; lo demás da el mismo `404`.
  Los perfiles se resuelven al consultar, así que un cambio de cargo vale desde la siguiente petición.
  El tablón pide al censo lo que necesita por `censo.ContactosCensoService` (hermanos activos, correos,
  búsqueda por número o nombre) y a acceso por `MembresiaService.personasConPerfiles`. Publicar,
  retirar y editar bloquean la fila (`FOR UPDATE`): el aviso (`AvisoAnuncio`, plantilla `anuncio`, un
  correo por dirección distinta, solo texto sin formato y enlace a `MANANTA_URL_PUBLICA`) sale una
  sola vez (`aviso_enviado_en`). **Texto con formato:** `comun.html.SaneadorHtml` (OWASP Java HTML
  Sanitizer) lo sanea al guardar con lista blanca (párrafos, negrita, cursiva, subrayado, listas, `h3`
  y enlaces `https`/`mailto` con `rel="noopener noreferrer nofollow"`). En la SPA, `mn-editor-texto`
  edita sin librerías externas y `mn-texto-formato` es el único componente que pinta HTML (vuelve a
  sanearlo; las plantillas siguen sin `[innerHTML]`).
- **Calendario (S22, `calendario`):** `evento` (V18) con `inicio` y `fin` en `timestamptz`; el tipo de
  acto se referencia por `(entidad_id, tipo_acto_id)` con `ON DELETE RESTRICT` y `TiposActoService`
  responde `409 en_uso` antes. La API recibe y devuelve fechas y horas locales de `Europe/Madrid` y el
  servidor convierte (un evento «todo el día» va de las 00:00 de su primer día a las 00:00 del día
  siguiente al último; sin hora de fin, `fin = inicio`). La consulta por rango es de solapamiento
  (`EventoRepository.enRango`). Qué ve cada persona en el portal se decide en la consulta: los
  `SOLO_CARGOS` solo si alguno de sus perfiles de la sesión (`MembresiaService.perfilesDeLaSesion()`)
  no es el perfil base `HERMANO`; lo demás da el mismo `404`. En la SPA, `shared/calendario` tiene los
  cálculos de fechas (texto `aaaa-mm-dd`, semana en lunes), el componente `mn-vista-calendario` (mes,
  semana, lista) y `PaginaCalendario`, que guarda vista y día en la URL y solo pide cuando cambia el
  rango.
- **Documentos (S23, `documentos`):** `documento_carpeta` (hasta 3 niveles, nombre único entre
  hermanas sin distinguir mayúsculas, padre por clave compuesta y `RESTRICT`), `documento`,
  `documento_version` (la vigente es la de número más alto; fichero de la política `documentos`, 20 MB)
  y `documento_destinatario` (V19). La visibilidad es de cada documento: `INTERNO` (solo Gestión) o, en
  el portal, `SOLO_CARGOS`, `TODOS` y `SELECCION`, todo evaluado en la consulta
  (`DocumentoRepository.VISIBLE`) con la ficha, los perfiles y el «tengo cargo» de la sesión; lo
  demás da el mismo `404`. `publicado_en`/`novedad_en` alimentan «Documentos recientes» (30 días).
  Cada descarga pasa por el backend (sin URL prefirmada), queda en la auditoría como
  `documento.descargar` (versión y origen `GESTION`/`PORTAL`) y está limitada a 60 por minuto y persona
  contando en la propia auditoría. `POST /api/documentos/alcance` calcula a cuántas personas llegaría
  una visibilidad antes de guardar.
- **Convocatorias (S24, `secretaria`):** `convocatoria`, `convocatoria_punto`,
  `convocatoria_destinatario` (perfiles o hermanos, como el tablón), `convocatoria_convocado` (copia de
  la lista al convocar: hermano o usuario, número y nombre; confirmación y asistencia) y
  `convocatoria_envio` (V20). Cada correo enviado queda en `convocatoria_envio` con la huella SHA-256
  del correo normalizado (nunca la dirección) y un único `(convocatoria_id, email_huella, tipo)`; el
  envío bloquea la fila de la convocatoria (`PESSIMISTIC_WRITE`), así que reenviar o pulsar dos veces
  no duplica. Al convocar se crea un evento del calendario con `origen = CONVOCATORIA` (columnas nuevas
  `evento.origen`/`origen_id`) mediante `EventosService.crearGestionado`; ese evento solo se cambia o
  cancela desde la convocatoria (`409 gestionado_por_convocatoria`). Para que `calendario` no dependa de
  `secretaria`, `calendario.api.UsoTiposActo` es una interfaz que `secretaria` implementa: borrar un
  tipo de acto usado por una convocatoria da `409 en_uso`. Quórum calculado en `CalculoQuorum`
  (`null` = mitad más uno; segunda sin mínimo = al menos 1 presente). Portal en
  `/api/portal/convocatorias` con `@SoloSesion` (solo las mías; lo demás, `404`).
- **Actas (S25, `secretaria`):** `acta` (una por convocatoria celebrada) y `acta_diligencia` (V21). Al
  aprobar: número correlativo por entidad y año de la reunión (cerrojo `pg_advisory_xact_lock` por
  entidad y año más único `(entidad_id, anio, numero)`), foto JSON de los datos de la reunión y de la
  entidad (`datos_reunion`) y PDF definitivo guardado como fichero del módulo `actas` con su SHA-256.
  **Inmutable en dos capas:** el servicio responde `409 acta_aprobada` y los triggers `acta_inmutable`
  y `acta_diligencia_inmutable` rechazan cualquier `UPDATE`/`DELETE` por SQL (solo se admite cambiar el
  PDF guardado al añadir una diligencia). El PDF lo maqueta `comun.pdf.DocumentoPdf` (membrete, bloques
  y el subconjunto de HTML de `SaneadorHtml` interpretado por `HtmlPdf`, nunca HTML libre); el libro del
  año, `LibroPdf` (portada con índice + `PDFMergerUtility`). Textos en `i18n/actas.properties`.
- **Envíos con enlace seguro (S26, `secretaria`):** `envio`, `envio_elemento` (acta aprobada o versión
  fija de un documento), `envio_destinatario` (un enlace por hermano) y `envio_acceso` (V22). El token
  (`TokenEnlace`: 256 bits, Base64url) solo existe en el correo, en el **fragmento** (`/enlace#token`):
  en la base de datos solo está su SHA-256 (único) y el correo del outbox es lo único que lo contiene.
  `EnlacesPublicosService` busca por hash con una consulta nativa que devuelve solo entidad e id del
  enlace, y a partir de ahí trabaja con `ContextoEntidad.ejecutarPara(entidad)` **antes** de abrir la
  transacción (`TransactionTemplate`), de modo que el filtro común de entidades vale igual que con
  sesión. Cualquier fallo (formato, inexistente, caducado, revocado, hermano de baja, entidad suspendida)
  es `404 enlace_no_disponible` con el mismo cuerpo. Los dos endpoints `/api/enlaces/*` llevan
  `@SinSesion` y están en `RutasPublicas`/`LoginConfig.RUTAS_SIN_SESION` (sin CSRF). Límites sin estado
  en memoria: `comun.seguridad.LimitadorPeticiones` cuenta por clave y minuto en `limite_ventana` (la IP
  va como HMAC; 30 por minuto e IP, 20 descargas por minuto y enlace; purga cada 15 min). Crear es
  idempotente por el id del envío; revocar y reenviar bloquean la fila del envío. Servir
  un acta usa `ActasService.pdfParaEnlace` (PDF vigente con diligencias) y un documento
  `DocumentosService.abrirParaEnlace` (versión fijada), ambos auditados con origen `ENLACE`.
- **Correo (S07, `comun.correo`):** `ServicioCorreo.encolar(CorreoNuevo)` renderiza la plantilla
  (Thymeleaf, `resources/correo/<plantilla>.html` y `.txt` dentro del marco con nombre, color y
  logotipo de la entidad; textos fijos en `correo/mensajes.properties`) y la deja en la tabla
  `correo_saliente` (outbox) en la transacción de quien llama. Remitente
  `"<Entidad> vía Mananta" <no-reply@…>` y `Reply-To` de la entidad si lo tiene. La tarea
  `EnvioCorreos` (cada 15 s, ShedLock) toma lotes con `FOR UPDATE SKIP LOCKED`, los envía con
  sendmail por la misma conexión y reintenta con espera exponencial (1 min → 6 h, 8 intentos); un
  rechazo 5xx queda `FALLIDO` al momento. Los envíos interrumpidos vuelven a la cola a los 15 min
  (al menos una vez). Los correos terminados se purgan a los 90 días. La marca la da el módulo
  `entidad` mediante la interfaz `ProveedorMarcaCorreo`.
- **Tareas programadas** (recibos, avisos de impago, caducidades): con bloqueo en BD (ShedLock,
  `comun.tareas`) para que solo una instancia las ejecute; `mananta.tareas.programadas=false` las
  apaga (pruebas).
- **Variables de entorno (S07):** `MANANTA_S3_ENDPOINT` (vacía en AWS), `MANANTA_S3_REGION`,
  `MANANTA_S3_BUCKET`, `MANANTA_S3_ACCESS_KEY`/`MANANTA_S3_SECRET_KEY` (vacías en AWS: rol de la
  tarea), `MANANTA_S3_PATH_STYLE`, `MANANTA_FICHEROS_TAMANO_MAXIMO` (25MB), `MANANTA_SMTP_HOST`,
  `MANANTA_SMTP_PORT`, `MANANTA_SMTP_AUTH`, `MANANTA_SMTP_USERNAME`, `MANANTA_SMTP_PASSWORD`,
  `MANANTA_SMTP_TLS` (`STARTTLS` en `prod`) y `MANANTA_CORREO_REMITENTE`. En `dev` todas tienen valor
  por defecto contra SeaweedFS y Mailpit de `deploy/dev`. `MANANTA_URL_PUBLICA` (S21) es la dirección
  pública de la aplicación para los enlaces de los correos (vacía: sin enlace; en `dev`,
  `http://localhost:4200`).

## 7. Seguridad transversal

- **Cifrado en columna (S06, `comun.cifrado`)** para DNI, IBAN, teléfono y dirección: el campo JPA
  lleva `@Convert(converter = CampoCifrado.class)` y se guarda como `vN:<iv>:<cifrado>` (AES-256-GCM,
  IV aleatorio de 12 bytes por valor, la versión `vN` como dato autenticado). Columna `TEXT`. Las
  claves vienen del entorno, nunca de la BD:
  - `MANANTA_CLAVES_CIFRADO`: versiones de clave `v1=<Base64 32 bytes>,v2=<…>`;
  - `MANANTA_CLAVE_CIFRADO_ACTIVA`: la versión con la que se cifra (`v2`);
  - `MANANTA_CLAVE_HUELLA`: clave HMAC distinta para las huellas de búsqueda.
  En `prod` las tres son obligatorias; `scripts/dev.sh` las genera en `.env`. Una clave nueva:
  `head -c 32 /dev/urandom | base64`.
- **Huella de búsqueda:** para buscar por DNI sin descifrar se guarda al lado `HuellaBusqueda.dni(…)`,
  un HMAC-SHA256 del DNI normalizado (sin espacios, puntos ni guiones, en mayúsculas), con índice
  `(entidad_id, <campo>_huella)`. Iguales valores dan la misma huella; distintos cifrados.
- **Cómo rotar la clave de cifrado:**
  1. Generar la clave nueva y añadirla sin quitar la anterior: `MANANTA_CLAVES_CIFRADO=v1=…,v2=…`.
  2. Activarla: `MANANTA_CLAVE_CIFRADO_ACTIVA=v2` y reiniciar las instancias (todas a la vez o
     primero desplegar la lista con las dos claves y después cambiar la activa).
  3. Los datos se re-cifran solos con `v2` cuando se vuelven a guardar (re-cifrado perezoso). Lo
     que queda con la anterior se ve con
     `SELECT count(*) FROM <tabla> WHERE <campo> LIKE 'v1:%'`.
  4. Solo cuando no quede ningún `v1:` en ninguna tabla cifrada (y haya caducado la última copia de
     seguridad que los contenga), retirar `v1` de la lista. Un valor con una versión que ya no está
     configurada no se puede leer: la aplicación da error, nunca devuelve el dato cifrado.
  La clave de huellas no rota así: cambiarla obliga a recalcular todas las huellas (tarea aparte, si
  algún día hace falta).
- **Auditoría (S06, `comun.auditoria`):** tabla `auditoria` de solo inserción (disparadores que
  rechazan `UPDATE`, `DELETE` y `TRUNCATE`; el repositorio no tiene métodos para ello). Cada fila:
  instante, usuario, entidad (nula en eventos de plataforma), acción (`modulo.verbo`), recurso e id,
  resultado (`EXITO`, `DENEGADO`, `ERROR`), IP y `detalle` JSON con valores técnicos simples (texto
  corto, números, lógicos, UUID) y el identificador de petición; **nunca datos personales** (ni
  nombres, ni correos, ni DNI). `Auditor.registrar(…)` toma usuario y entidad del contexto y se une a
  la transacción de quien llama (si la operación se deshace, el registro también);
  `registrarDenegado(…)` y `registrarPara(…)` van en transacción propia para que el rastro quede
  aunque la operación falle. Hoy se registran: `sesion.entrar` (y su rechazo por usuario bloqueado),
  `sesion.salir`, `sesion.cierre_remoto`, `entidad.cambiar`, `acceso.denegado` (sin permiso),
  `acceso.cruzado`, `fichero.subir|descargar|enlace|borrar` y `correo.encolar`. Todo servicio que
  escriba datos personales o dinero debe llamar al `Auditor` (lo vigila la revisión de cada *slice*).
  Los rechazos por CSRF no se auditan (los provoca cualquier página ajena). Accesos del SuperAdmin a
  datos de una entidad, siempre auditados (S08).
- **Errores:** `ProblemDetail` (RFC 9457) con `error` estable (`CodigoError`). OpenAPI publica el
  esquema `Problema` como respuesta `default` de cada operación y el catálogo de códigos en la
  descripción de la API.
- **Logs:** cada petición lleva un identificador (`X-Request-Id` del proxy si es válido, o uno nuevo)
  que se devuelve en la respuesta, va en el MDC (`peticion`) y en el `detalle` de la auditoría. Una
  línea por petición con método, ruta sin parámetros, estado y duración; nunca cabeceras (`Cookie`,
  `Authorization`), parámetros ni cuerpos. En `prod` los logs salen en JSON (formato ECS de Spring
  Boot) por la salida estándar.
- CSRF con cookie `XSRF-TOKEN` (soporte nativo de Angular), cabeceras de seguridad (CSP estricta,
  HSTS), límites de frecuencia en endpoints sensibles.
- Validación con Jakarta Validation en la API y en el formulario; el backend nunca confía en el
  frontend.
- **Protección de datos (S44):** `comun.privacidad.DatosPersonalesHermano` es el contrato que implementa cada
  módulo con datos de un hermano (`acceso`, `tesoreria`, `secretaria`, `reservas`, `donativos`, `tablon`,
  `documentos`): sección de la exportación, impedimentos para suprimir, fecha de la última operación, supresión y
  anonimización, siempre con `entidad_id` explícito. `censo.ProteccionDatosService` los recorre sin que censo dependa
  de esos módulos. Tareas programadas con ShedLock: `AnonimizacionHermanos` (03:47) anonimiza las fichas cuyo
  `conservar_hasta` venció y `PurgaRemesas` (03:52) borra XML e IBAN de remesas de más de 14 meses. Un hermano
  suprimido no se edita (`409 datos_suprimidos`) ni aparece en búsquedas ni listados.

## 8. Despliegue

**Fase 1 — VPS con Docker Compose:** Nginx (TLS y estáticos del frontend) → `mananta-backend`
(1..n réplicas) → PostgreSQL 18 + SeaweedFS; auth-server y su PostgreSQL en el mismo VPS o en otro.
Copias de seguridad diarias de PostgreSQL y SeaweedFS fuera del VPS, con restauración probada.

**Fase 2 — AWS (cuando crezca):** ECR (imágenes) → ECS Fargate (backend, auth-server) detrás de ALB
con WAF; RDS PostgreSQL; S3 para ficheros; SES o el mismo SMTP para correo; Secrets Manager para
secretos. Como la configuración es por variables de entorno y el almacenamiento es S3, el código no
cambia.

## 9. Tesorería: notas de diseño

- **Recibo:** `(entidad_id, hermano_id, pagador_id, concepto, periodo, importe, estado, remesa_id)`;
  clave única `(entidad_id, hermano_id, ejercicio, mes_inicio)` (ordinarios) para que regenerar no duplique;
  la cuota es anual y el recibo es un plazo de ella (S27). Los extraordinarios (S28) son recibos de tipo
  `EXTRAORDINARIA` con `cuota_extraordinaria_id`, sin generación ni categoría, y clave única `(entidad_id,
  cuota_extraordinaria_id, hermano_id, plazo)`; comparten el correlativo `(entidad_id, ejercicio)` y el
  bloqueo por entidad con los ordinarios (`NumeradorRecibos`). Cobros (S29): tabla `cobro` (no se borra, se
  anula con motivo) y `recibo.importe_cobrado`/`estado`/`version`; `CobrosService` bloquea las filas
  (`FOR UPDATE`), comprueba la versión y recalcula el estado en la misma transacción. S30 solo debe tomar
  recibos de `RecibosService.remesables()`.
- **Cuota de ingreso y plazos largos (S50, `V41`):** la cuota de ingreso es una `cuota_extraordinaria` con
  `ingreso = true`, emitida para un solo hermano; sus recibos son `EXTRAORDINARIA` como los demás. Duración = plazos ×
  meses de `frecuencia`, limitada por `cuota_configuracion.duracion_maxima_meses` (12–60, también en `CHECK`). Solo el
  primer cobro se limita al ejercicio actual ±1. `cobrarIngreso` compara `previas` bajo el bloqueo de
  `NumeradorRecibos` para no cobrar dos veces (`409 ingreso_ya_cobrado`).
- **Cobro por asistencia (S49, `V42`):** `cuota_extraordinaria.convocatoria_id` (FK compuesta a `convocatoria`) con
  alcance `ASISTENTES`; las categorías del filtro reutilizan `cuota_extraordinaria_categoria`. Tesorería lee la
  asistencia solo con `secretaria.AsistenciaCobroService` (ids de ficha presentes y recuentos, sin datos personales);
  al emitir o añadir los que faltan bloquea la convocatoria (`PESSIMISTIC_WRITE`) para que nadie reabra la lista a
  la vez, y exige que esté celebrada (`409 asistencia_abierta`). «Quién pagó en mano» usa
  `CobrosService.cobrarDeCuota`: bloquea los recibos de la cuota de esos hermanos y los cobra con un mismo lote,
  aunque tengan pagadores distintos (el cobro conjunto de S29 exige un solo pagador).
- **Remesa SEPA (S30):** agrupa los recibos por pagador y mandato → un adeudo por pagador
  (`remesa_adeudo`, con copia cifrada del IBAN, y `remesa_recibo`). XML `pain.008.001.08` validado contra el
  XSD oficial antes de guardarlo (cifrado); la secuencia FRST/RCUR sale del historial del mandato (cargos en
  remesas no anuladas o `fecha_ultimo_cobro`). Envío por fichero o manual (relación de cargos). Estados
  `GENERADA` → `CARGADA` (cobros `DOMICILIACION`) o `ANULADA` (recibos a pendientes). El generador y
  `comun.sepa` (juego de caracteres, días TARGET) no acceden a datos, para reutilizarlos en S39.
- **Devoluciones (S31):** `LectorPain002` (puro, parser XML sin DTD) lee `pain.002.001.03` y `.001.10`; el cruce
  es por `remesa.msg_id` + `remesa_adeudo.end_to_end_id` dentro de la entidad activa. Un adeudo se devuelve una
  sola vez (`remesa_adeudo.devuelto`): el cobro `DOMICILIACION` de cada recibo se anula con motivo y el recibo
  pasa a `DEVUELTO` (sin `remesa_id`). Cada fichero se recuerda por su huella SHA-256 por entidad
  (`devolucion_importacion`, sin guardar el fichero). Los gastos son un recibo `GASTOS_DEVOLUCION` al pagador.
  Un pagador con recibos `DEVUELTO` queda fuera de la remesa (`RECIBOS_DEVUELTOS`) hasta «volver a remesar».
- **Sin cobros dobles (estabilización E6, `V28`):** el cobro `DOMICILIACION` solo se deshace con la devolución
  (nunca con «anular cobro»). `recibo.devuelto_desde` marca una devolución sin resolver: si un cobro de ventanilla
  posterior se anula, el recibo vuelve a `DEVUELTO`; se limpia al volver a remesar o anular. `remesa.descargada`
  guarda la primera descarga: anular una remesa descargada o con la fecha de cobro alcanzada exige `confirmado`.
  Los rechazos sobre una remesa `GENERADA` sacan sus recibos como `DEVUELTO` sin cobro; el rechazo total
  (`GrpSts=RJCT` o `POST …/remesas/{id}/rechazo`) devuelve todos los cargos pendientes.
- **Mis recibos (S32):** `/api/portal/recibos` con `@SoloSesion` (`RecibosPortalController`). La ficha sale de
  `MembresiaService.hermanoDeLaSesion()` y la regla va en la consulta (`RecibosPortalService.VISIBLES`):
  `entidad_id` activa, no `ANULADO` y `hermano_id = yo OR pagador_id = yo`, con el pagador fijado en el recibo al
  generarlo. Cualquier otro id da el mismo `404 no_encontrado`. Vistas propias sin versión, notas de cobro ni
  cobros anulados; el PDF (`ReciboPdfService.delPortal`) tampoco las lleva y comparte el límite de 30/min.
- **Libro (S33, `V29`):** `movimiento (entidad_id, ejercicio, fecha, tipo INGRESO|GASTO|TRASPASO, cuenta_id,
  cuenta_destino_id, categoria_id, importe, origen MANUAL|COBRO|REMESA|RECTIFICACION|FACTURA, cobro_id, remesa_id,
  rectifica_id, pago_factura_id)`. `LibroService` apunta en la misma transacción que `CobrosService` (un apunte por cobro),
  `RemesasService.cargar` (uno por remesa y categoría) y `DevolucionesService` / anular cobro (una rectificación
  negativa por cobro, con la fecha de la anulación); índices únicos parciales los hacen idempotentes. Saldos:
  `cuenta_tesoreria.saldo_apertura` en su `ejercicio_apertura` + movimientos (traspasos incluidos). Para pasar a
  partida doble, cada movimiento podrá descomponerse en apuntes con el `codigo_pgc` de cuenta y categoría.
- **Proveedores y facturas recibidas (S34, `V30`):** `proveedor` (NIF, teléfono e IBAN cifrados; NIF único por
  huella `nif-proveedor`), `factura_recibida` (`PENDIENTE|PAGADA|ANULADA`, número único por proveedor, fichero en el
  módulo de ficheros `facturas` con clave ajena diferida porque JPA escribe el registro al confirmar) y
  `pago_factura` (un único pago `VIGENTE` por factura, índice parcial). `FacturasRecibidasService.pagar` bloquea la
  factura y en la misma transacción crea el pago y un gasto de origen `FACTURA`; deshacer deja una
  `RECTIFICACION` de tipo `GASTO` con fecha de hoy. `AvisoVencimientosFacturas` (diario a las 8:00 de Madrid,
  ShedLock) envía un resumen por entidad a quien tenga Tesorería EDITAR (`MembresiaService.personasConPermiso`) y
  marca `aviso_plazo` / `aviso_vencida` en la misma transacción. Días de aviso en `cuota_configuracion`.
- **Informes de tesorería (S35, sin migración):** `InformesTesoreriaService` solo lee: agrega `movimiento`,
  `cuenta_tesoreria`, `recibo` y `factura_recibida` con la misma fórmula que el libro y el cierre, y no crea
  ejercicios al consultar (el de hoy sale vacío; otro sin datos, `404 ejercicio_no_encontrado`). `ExportadorInformes` escribe las mismas tablas en Excel
  (fastexcel) y PDF (`comun/pdf/InformePdf`); descargas con `LimitadorPeticiones` (10/min por usuario, clave
  común) y auditoría `informe_tesoreria.exportar`.
- **Ejercicio (S33):** `ejercicio_contable` se crea al usarse con las fechas del inicio de ejercicio de ese
  momento. `EjerciciosContablesService.exigirAbierto` bloquea la fila en modo compartido y el cierre en
  exclusiva. Cerrado → `409 ejercicio_cerrado` en el servicio y *triggers* en `movimiento`, `saldo_ejercicio`,
  `ejercicio_contable` (no se reabre) y `cuenta_tesoreria` (saldo de apertura).
  Estabilización E7: crear y cerrar ejercicios se serializa por entidad (`pg_advisory_xact_lock`); consultar no
  crea ejercicios (el de hoy se devuelve vacío sin guardarlo, `buscarParaConsulta`); el inicio de ejercicio no
  cambia si ya hay ejercicios o recibos (evento `InicioEjercicioCambiando`, `422`); un apunte automático anterior
  a la apertura de su cuenta la adelanta (`cubrirEjercicio`) y remesas o devoluciones con su ejercicio cerrado se
  apuntan hoy (`fechaApunte`). Una sola fórmula de saldos (`saldosDetalle`) para cierre, cuentas e informes.
