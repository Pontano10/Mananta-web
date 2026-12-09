---
description: Genera la ficha detallada (prompt de trabajo) de un slice del backlog sin implementarlo
---
*Slice*: $ARGUMENTS (obligatorio, por ejemplo `S15`).

1. Lee su sección en `backlog.md`, la plantilla de `docs/slices/README.md`, las secciones de
   `docs/ESPECIFICACION.md` y `docs/ARQUITECTURA.md` que le afecten y las fichas de los *slices* de los
   que depende (lo que ya existe en el código manda sobre lo planificado).
2. Escribe `docs/slices/Sxx-nombre.md` con la plantilla: objetivo, leer antes, alcance (incluye / no
   incluye), diseño (migración, API con permisos y códigos de error, pantallas), pruebas obligatorias
   (siempre autorización y acceso cruzado entre entidades), STRIDE breve y «hecho cuando».
3. Si el *slice* toca normativa (SEPA, modelo 182, VeriFactu, RGPD), cita la norma y la versión vigente
   y marca lo que haya que confirmar.
4. Si es demasiado grande para un PR revisable, divídelo (Sxx-a, Sxx-b) y actualiza `backlog.md`.
5. Si surge una decisión de negocio que solo puedo tomar yo, no la inventes: añádela a «Decisiones
   pendientes» de `docs/ESPECIFICACION.md` y pregúntamela, una sola vez y con recomendación.
6. Commit de la ficha. Respuesta en ≤ 8 líneas con lo más relevante y las dudas, si las hay.
