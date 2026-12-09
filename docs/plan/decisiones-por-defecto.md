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
