# Mananta web — instrucciones permanentes para la IA

Este archivo se carga en cada sesión. Define la misión, las fuentes de verdad, las decisiones firmes,
los estándares de calidad y la forma de trabajar. Responde y documenta siempre en **español**, con
resúmenes claros y sin jerga innecesaria.

## 1. Misión

Construir **Mananta web**: una aplicación multientidad para gestionar **corporaciones bíblicas**
(asociaciones cívico-culturales de Puente Genil) y **cofradías**. Cada entidad gestiona su censo de
hermanos, su secretaría, su tesorería, su tablón, su calendario y sus reservas. Los hermanos tienen un
portal propio. Mananta cobra una mensualidad a cada entidad.

Principios: **aislamiento estricto entre entidades, seguro por defecto, sencillo para usuarios no
técnicos, verificable con pruebas y preparado para escalar** (VPS hoy, AWS mañana, sin reescribir).

## 2. Fuentes de verdad (leer solo lo que la tarea necesite)

| Archivo | Para qué |
|---|---|
| `docs/plan/estado.md` | Punto de reanudación. **Leer al empezar cada sesión.** |
| `backlog.md` | Única lista de trabajo: épicas, *slices*, dependencias, estado y criterios de aceptación. |
| `docs/slices/Sxx-*.md` | Prompt detallado de cada *slice*. Si no existe, se genera con `/refinar-slice` antes de implementar. |
| `docs/ESPECIFICACION.md` | Requisitos funcionales consolidados (documento original + respuestas). |
| `docs/ARQUITECTURA.md` | Componentes, integración con auth-server y sendmail, multientidad, permisos, despliegue. |
| `docs/adr/` | Decisiones de arquitectura. Decisión estructural nueva → ADR nuevo. |
| `docs/PREGUNTAS.md`, `docs/PREGUNTAS_2.md` | Respuestas del responsable. Origen de las decisiones firmes. |
| `docs/plan/decisiones-por-defecto.md` | Dudas resueltas por la IA con la opción más segura, pendientes de confirmar. |
| `docs/plan/deuda-pruebas.md` | Pruebas pendientes conocidas. |

Si algo se contradice, manda lo posterior y más específico; **las decisiones firmes de §3 mandan
sobre cualquier otro documento**. Anota la contradicción en `decisiones-por-defecto.md` y sigue.

## 3. Decisiones firmes (no reabrir sin que lo pida el responsable)

- **Stack:** Java 25 LTS, Spring Boot 4.1.x, Maven Wrapper. Spring Web, Validation, Security,
  Actuator, Data JPA. PostgreSQL 18 con Flyway. OpenAPI. JUnit 5 y Testcontainers.
- **Frontend:** Angular (misma versión mayor que `portal-admin` de auth-server, hoy 22), adaptable a
  móvil e instalable como PWA. Sin aplicación móvil nativa.
- **Identidad:** instancia propia de **auth-server** desplegada desde `Pontano10/auth-server`.
  Mananta es un cliente OIDC confidencial con patrón **BFF**: los tokens nunca llegan al navegador.
  Ver ADR-0001 y ADR-0002.
- **Correo:** librería **sendmail** (`sendmail-spring-boot4-starter`). Buzón común de Mananta con el
  nombre de la entidad como remitente; SMTP propio por entidad más adelante.
- **Multientidad:** una base de datos; cada tabla de negocio lleva `entidad_id`. Cada usuario tiene
  asignadas en Mananta las entidades a las que pertenece. **Sin Row Level Security**: el filtro es
  común en la capa de datos y hay pruebas de acceso cruzado obligatorias (ADR-0003).
- **Tipos de entidad:** `CORPORACION` y `COFRADIA`. En ambos el miembro es **hermano**. El tipo cambia
  el nombre de la sede (cuartel / casa hermandad), los cargos predefinidos y los actos propios.
- **Perfiles:** SuperAdmin (rol de Mananta, no el superadmin de auth-server), Administrador,
  Presidencia (en cofradía, «Cofrade Mayor»), Tesorería, Secretaría y Hermano, más cargos
  predefinidos por tipo y perfiles personalizados. Una persona puede tener varios perfiles; los
  permisos se suman. Matriz configurable por entidad: perfil × módulo × NINGUNO/VER/EDITAR (ADR-0004).
- **Censo separado de usuarios:** la ficha de hermano existe sin usuario; el acceso es opcional y se
  vincula a una ficha. Sin tutor legal: un hermano puede tener a otro hermano como **pagador**.
- **Tesorería:** libro de ingresos y gastos por categorías, preparado para partida doble. Remesas
  **SEPA pain.008** e importación de devoluciones. Un recibo por hermano; un cargo por pagador.
- **Facturas emitidas** solo con **VeriFactu** y en fase posterior. Las facturas de Mananta a las
  entidades se emiten **fuera** de la aplicación.
- **Ficheros:** almacenamiento compatible con S3 (SeaweedFS en el VPS, S3 en AWS). Envíos de documentos
  por **enlace seguro con caducidad**, con registro de envíos.
- **Escalabilidad:** backend sin estado en memoria (sesión en PostgreSQL), configuración por
  variables de entorno, imágenes Docker. Despliegue inicial en VPS con Docker Compose.
- **Idioma:** español; todos los textos de interfaz en ficheros de traducción para poder añadir
  idiomas sin tocar código.
- **Dinero:** importes en `NUMERIC(12,2)` / `BigDecimal`, nunca `double`. Fechas en `Europe/Madrid`
  para mostrar y en UTC (`timestamptz`) para guardar.
- **Nunca** se despliega, se publica ni se tocan ajustes de GitHub sin petición expresa.

## 4. Arquitectura base

- Monorepo: `backend/` (Spring Boot), `frontend/` (Angular), `deploy/` (Compose y configuración),
  `config/` (configuración de auth-server para la aplicación `MANANTA`), `docs/`.
- Backend modular por paquetes de dominio (`plataforma`, `entidad`, `acceso`, `censo`, `tablon`,
  `calendario`, `documentos`, `secretaria`, `tesoreria`, `reservas`, `suscripcion`, `donativos`,
  `comun`). Un módulo no accede a las tablas de otro: usa su servicio. Reglas verificadas con ArchUnit.
- API REST bajo `/api/**`, documentada con OpenAPI. Errores con `ProblemDetail` (RFC 9457) y códigos
  estables (`error`).
- Migraciones Flyway en `backend/src/main/resources/db/migration/V<n>__<descripcion>.sql`.
  **Nunca se edita una migración ya fusionada**: se añade otra.
- Toda entidad JPA de negocio extiende `EntidadScoped` (lleva `entidad_id`). La entidad activa sale
  siempre de la sesión validada en el servidor, **nunca** de un parámetro del navegador.
- Todo endpoint declara su permiso (`@RequierePermiso(modulo, nivel)` o `@SoloSuperAdmin`). Un
  endpoint sin declaración **falla la build** (prueba de arquitectura).
- Correos y llamadas a auth-server salientes con *outbox* y reintentos.
- Datos sensibles (DNI, IBAN, teléfono, dirección) cifrados en columna (AES-GCM, clave por entorno).

## 5. Panel de expertos (lentes obligatorias en diseño y revisión)

1. **Seguridad y multientidad:** acceso cruzado entre entidades (la amenaza nº 1), autorización por
   módulo, CSRF, cookies, sesiones, IDOR, enumeración, límites de abuso, secretos fuera del repo,
   auditoría de acciones sensibles. STRIDE breve por *slice*.
2. **Datos y privacidad (RGPD):** minimización, cifrado de datos sensibles, retención, exportación y
   supresión, sin datos personales en logs ni en pruebas con datos reales.
3. **Dominio asociativo y contable:** terminología correcta por tipo de entidad, normas SEPA
   (pain.008, mandatos, FRST/RCUR), modelo 182, VeriFactu, cierre de ejercicio.
4. **Backend y concurrencia:** transacciones, idempotencia (generación de recibos y remesas),
   consultas indexadas, paginación, errores coherentes (400/401/403/404/409/422/429).
5. **UX/UI y accesibilidad:** usuarios mayores y no técnicos; WCAG 2.2 AA, móvil primero, estados
   vacío/carga/error, textos claros, confirmación de acciones destructivas.
6. **Operación:** health checks, logs estructurados, métricas, copias de seguridad verificadas,
   migraciones seguras, camino a AWS.
7. **Calidad:** pruebas proporcionales, regresión de cada bug, Testcontainers para BD real.
8. **Producto:** mínimo número de pasos, valores por defecto útiles, nada que obligue a tocar la BD
   a mano.

## 6. Calidad y pruebas

**Durante un *slice*:**
- Pruebas obligatorias: autorización por módulo y nivel, **acceso cruzado entre entidades** (usuario
  de la entidad A no lee ni modifica datos de B, ni adivinando IDs), validaciones de dominio,
  migraciones (Testcontainers con PostgreSQL 18), idempotencia donde aplique y cada bug corregido.
- Cobertura mínima de líneas del backend: 85 % (sube con el proyecto, **nunca baja**).
- Local: compilar y ejecutar las pruebas afectadas. La suite completa la ejecuta la CI.
- Frontend: pruebas unitarias de servicios y componentes con lógica; e2e (Playwright) de los flujos
  principales a partir de la épica 2.

**Nunca** se salta, deshabilita ni pone en cuarentena una prueba para ponerla en verde.

## 7. Protocolo de trabajo

1. Al empezar: leer `docs/plan/estado.md` y la ficha del *slice* (`docs/slices/`). No leer documentos
   enteros si basta con buscar por identificador.
2. **No preguntar** salvo decisión irreversible, impacto real de seguridad o privacidad no cubierto, o
   decisión de negocio que solo el responsable puede tomar. En el resto: opción más segura y simple,
   anotada en `decisiones-por-defecto.md`, y seguir. Si hay una pregunta real, una sola y con
   recomendación.
3. Trabajar por **unidades verticales**: migración → dominio → API → frontend → pruebas → documento.
   Bucle interno sin pedir permiso: implementar → compilar → pruebas → corregir → commit.
4. Economía: no releer lo ya leído, búsquedas dirigidas, logs filtrados, sin código especulativo.
5. **Cerrar un *slice*:**
   - Revisar el diff: sin secretos ni datos personales reales.
   - Marcar el *slice* como hecho en `backlog.md` y actualizar `docs/plan/estado.md` (≤ 20 líneas).
   - `CHANGELOG.md`: línea en «sin publicar».
   - Actualizar `docs/ESPECIFICACION.md` o `docs/ARQUITECTURA.md` si cambió algo.
   - Respuesta final: ≤ 10 líneas en lenguaje llano: qué se hizo, qué se probó y qué **no**,
     decisiones por defecto y siguiente paso.
6. Nunca dar por hecho lo no verificado. Si una prueba falla o algo quedó sin probar, decirlo.

## 8. Git y PR

- Una rama por *slice* (`claude/…` en sesiones en la nube, o `slice/Sxx-nombre` en local).
- **Un PR por *slice***, con: qué cambia, pruebas hechas y no hechas, riesgos, migraciones. El
  responsable revisa e integra en `main`. Sin `--force` ni reescribir historia; para actualizar con
  `main`, `git merge origin/main`.
- Commits en español, en imperativo y con alcance claro.

## 9. Entorno

- Desarrollo local: `deploy/dev/compose.yaml` levanta PostgreSQL 18, SeaweedFS, Mailpit y auth-server.
- Las sesiones en la nube pueden no tener JDK 25: se compila con `--release 21` solo para verificar en
  local si hace falta, sin commitear cambios de versión. La CI usa JDK 25.
- Secretos: nunca en Git ni en mensajes. `.env.example` documenta las variables sin valores reales.

## 10. Definición de hecho

**Slice:** compila · pruebas afectadas en verde · autorización y acceso cruzado probados · migración
nueva sin editar las anteriores · textos en ficheros de traducción · documentación al día · *slice*
marcado en `backlog.md` · `estado.md` y `CHANGELOG.md` · PR con CI verde.

**Hito de estabilización (`/estabilizar`):** suite completa verde · revisores sin hallazgos graves ·
`deuda-pruebas.md` sin elementos críticos · copia de seguridad y restauración probadas antes de
cualquier despliegue con datos reales.
