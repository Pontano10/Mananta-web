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
| 2026-12-09 | Visibilidad del SuperAdmin | No ve datos internos de las entidades salvo soporte explícito y auditado. | Minimización de datos (RGPD). |
