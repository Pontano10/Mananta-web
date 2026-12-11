# Decisiones por defecto

Dudas resueltas por la IA con la opción más segura y sencilla, **pendientes de confirmar** por el
responsable. Si alguna no encaja, se corrige y se anota aquí la respuesta.

| Fecha | Tema | Decisión | Motivo |
|---|---|---|---|
| 2026-12-09 | Entidades en auth-server | No se usan grupos de auth-server; membresías en Mananta (ADR-0001). | Límite de 200 grupos por aplicación en auth-server, roles globales y respuesta 6. |
| 2026-12-09 | Origen de las librerías | `auth-rs-lib` 0.2.x y `sendmail` 0.2.x desde **Maven Central** (las publica construk). Si `Pontano10/*` se separa, se publicarán desde allí (GitHub Packages). | Están publicadas; compilar desde los forks no aporta nada mientras el código sea el mismo. |
| 2026-12-09 | Versión de Spring Boot | 4.1.x, como fija la especificación (auth-server ya usa 4.2.0). Subir a 4.2 sería un ADR. | Decisión firme del documento original. |
| 2026-12-09 | Paquete raíz y `groupId` | `es.mananta`. | Provisional; cambiarlo antes de S01 si hay dominio o empresa propios. |
| 2026-12-09 | Librería de componentes | Angular Material. | Accesible, mantenida por el equipo de Angular. |
| 2026-12-09 | Antigüedad en reingresos | Solo cuenta el periodo actual, configurable por entidad. | Regla más habitual; se confirma en S16. |
| 2026-12-09 | Versiones de S01 | Spring Boot 4.1.3 (último parche de 4.1), springdoc-openapi 3.1.1, ArchUnit 1.5.1, Testcontainers 2 (gestionado por Boot), JaCoCo 0.8.16, Maven 3.10.2 por el *wrapper*. | Últimas versiones estables compatibles con Boot 4.1. |
| 2026-12-09 | Umbral de cobertura | Activo desde S01 (85 % de líneas), excluida solo la clase de arranque. | Es más fácil mantenerlo desde el principio que subirlo después. |
| 2026-12-09 | Hilos virtuales | `spring.threads.virtual.enabled=true`. | Java 25; mejor uso de recursos con muchas peticiones de E/S. Se revisa si aparece algún problema de *pinning*. |
| 2026-12-09 | Visibilidad del SuperAdmin | No ve datos internos de las entidades salvo soporte explícito y auditado. | Minimización de datos (RGPD). |
| 2026-12-09 | Almacenamiento S3 | **SeaweedFS** (`chrislusf/seaweedfs`, versión fijada) en desarrollo y en el VPS, en lugar de MinIO. El código usa solo la API S3 (AWS SDK v2). | MinIO dejó de publicar imágenes Docker. SeaweedFS es Apache 2.0, compatible con S3 y se probó aquí: subida y descarga firmadas, y acceso anónimo denegado. |
| 2026-12-09 | Versión de auth-server en desarrollo | Submódulo Git `externo/auth-server` fijado por commit. | El commit queda en el historial y la CI prueba exactamente esa versión; una variable de `.env` no se revisa. |
| 2026-12-09 | Secretos de desarrollo | `scripts/dev.sh` los genera aleatorios en `.env`. La contraseña de la base de Mananta en dev es `mananta-dev-only`, la misma que el perfil `dev`. | Evita contraseñas publicadas para servicios con datos; la base local solo escucha en `127.0.0.1` y el backend arranca sin configuración extra. |
| 2026-12-09 | Back-Channel Logout y webhook en local | No se configuran en el entorno de desarrollo. | auth-server solo los envía por HTTPS a IP autorizadas. Se configuran en S45. |
| 2026-12-09 | Traducciones | `@ngx-translate` 18 con ficheros JSON en `public/i18n/`. | El i18n nativo de Angular compila un paquete por idioma; la ficha exige cambiar de idioma sin recompilar. |
| 2026-12-09 | Versión de Node | 26.15.0 (`frontend/.node-version`), la misma línea que `portal-admin` de auth-server. | Versión de seguridad más reciente de Node 26. |
| 2026-12-09 | Fuentes e iconos | Fuentes del sistema y SVG en línea; sin Google Fonts ni fuente de iconos. | La CSP estricta de producción (S45) no permite orígenes externos y así no se envían datos a terceros. |
| 2026-12-09 | Color secundario por defecto | `#7a5300` (ocre oscuro) junto al granate `#6b1d2e`. | Ambos superan 4,5:1 con texto blanco y sobre fondo blanco. Se cambia cuando haya identidad visual de Mananta. |
| 2026-12-09 | e2e desde S02 | Playwright + axe-core para el layout (360 y 1440 px, teclado, WCAG 2.2 AA). | La ficha pide comprobar el layout con teclado y lector de pantalla; CLAUDE.md preveía e2e desde la épica 2. |
| 2026-12-10 | Discovery de auth-server | Se resuelve en el primer login (`RegistroAuthServer`), no al arrancar. | El backend arranca y sirve el resto aunque auth-server esté caído; con la autoconfiguración de Boot no arrancaría. |
| 2026-12-10 | Respuesta de `POST /api/salir` | `200` con `{"url": …}` del cierre en auth-server, en lugar de una redirección `302`. | La SPA llama con `fetch`, que no puede seguir una redirección a otro origen; la navegación la hace la SPA. |
| 2026-12-10 | `id_token_hint` en el cierre | El ID token viaja una vez en la dirección de cierre de auth-server (RP-Initiated Logout estándar). | auth-server lo usa para identificar la sesión y la marca; no sirve como credencial para la API. Es la única vez que un token pasa por el navegador. |
| 2026-12-10 | `logout_token` sin `sub` | Se rechaza (400), aunque el estándar admite solo `sid`. | auth-server siempre envía `sub` y `sid`; Spring Session solo indexa las sesiones por persona (`sub`). |
| 2026-12-10 | `jti` repetido | 400, como pide la ficha. | auth-server firma cada reintento con un `jti` nuevo: solo se rechaza la repetición exacta de un token (reenvío malicioso). |
| 2026-12-10 | Rol SuperAdmin | Se lee del claim `roles` de UserInfo (`ROLE_MANANTA_superadmin`) al entrar. | Es donde lo publica auth-server; un cambio de rol se aplica en el siguiente login (como máximo 8 h). |
| 2026-12-10 | Usuario bloqueado | No puede entrar, y su sesión se cierra en la siguiente llamada a `/api/yo`. | Seguro por defecto. El bloqueo llegará por el webhook de eventos (S09/S45). |
| 2026-12-10 | Cookie de sesión en código | `comun.seguridad.SesionConfig` define `MANANTA_SESION`; `mananta.sesion.cookie-segura=false` solo en `dev`. | En Boot 4 las propiedades `server.servlet.session.cookie.*` no llegan a Spring Session (salía `SESSION` sin `HttpOnly`); lo cubre una prueba. |
| 2026-12-10 | `.env` en el perfil `dev` | `spring.config.import: optional:file:../.env[.properties]`. | El backend local tiene el secreto del cliente sin exportar variables; en `prod` no se importa nada. |
| 2026-12-10 | Error CSRF | Código propio `csrf_invalido` (403) en lugar de `sin_permiso`. | Distingue un token caducado de una falta de permiso; el frontend puede tratarlo aparte más adelante. |
| 2026-12-10 | Menú de usuario en móvil | Icono con nombre accesible «Menú de …» que abre «Salir». | En móvil no cabe el nombre en la barra y sin él no se podría salir. |
| 2026-12-10 | Filtro de entidad | `@FilterDef(autoEnabled, applyToLoadByKey)` con parámetros resueltos desde `ContextoEntidad` en cada consulta, en lugar de activarlo «al inicio de cada petición». | Con `open-in-view: false` cada transacción abre su propia sesión de Hibernate; así ninguna se queda sin filtro, y `findById` también se filtra. |
| 2026-12-10 | Sin contexto de entidad | Las consultas filtran por un UUID inexistente (no devuelven nada) e insertar falla. Ver todo exige `ejecutarComoPlataforma(motivo, …)`, que se registra. | Seguro por defecto, como pide la ficha. |
| 2026-12-10 | Endpoint sin entidad activa | `409 sin_entidad_activa` (nuevo código); la SPA recarga la sesión y lleva a «Elige tu entidad». | Distingue «elige entidad» de un permiso denegado. |
| 2026-12-10 | Entidad suspendida | `403 entidad_suspendida` en todo salvo `/api/yo`, el cambio de entidad y `/api/salir`; no aparece en `entidades` ni se activa sola. `SOLO_LECTURA` permite entrar (su efecto llega con la suscripción). | La persona puede ver qué pasa, elegir otra entidad o salir. |
| 2026-12-10 | Membresía activa | Basta `estado = 'ACTIVA'`; `desde`/`hasta` son informativas. | Lo más simple; las bajas fijan `estado = 'BAJA'` y `hasta`. |
| 2026-12-10 | Recurso de ejemplo `nota` | Clases y migración (`db/prueba/V1000__nota_prueba.sql`) solo en `src/test`, cargadas por las pruebas de integración, en lugar de un perfil `test`. | No llega nunca al JAR de producción, ni por error de configuración. |
| 2026-12-10 | Usuario bloqueado | Desde S05 se detecta en cualquier petición (no solo en `/api/yo`): sesión cerrada y `401`. | El filtro de contexto ya consulta al usuario en cada petición. |
| 2026-12-10 | Selector de entidad | Solo aparece con dos o más entidades. En móvil (< 600 px) no cabe en la barra: «Cambiar de entidad» está en el menú de usuario y lleva a la pantalla de elección. Al cambiar se vuelve al inicio. | Menos ruido para quien tiene una sola entidad; no quedan en pantalla datos de la entidad anterior. |
