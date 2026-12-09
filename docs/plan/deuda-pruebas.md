# Deuda de pruebas

Pruebas conocidas que faltan, con su prioridad. Se vacía en cada `/estabilizar`; nada **crítico** puede
quedar aquí antes de un despliegue con datos reales.

| Fecha | Slice | Prueba que falta | Prioridad | Motivo |
|---|---|---|---|---|
| 2026-12-09 | S01 | `docker build` completo (etapa de compilación dentro de la imagen) | Media | En la sesión en la nube Maven no confía en el certificado del proxy dentro del contenedor. La etapa de ejecución sí se probó (arranque con PostgreSQL 18, *health check*, usuario sin privilegios, sin documentación en `prod`). Lo cubre el job `imagen` de la CI. |
| 2026-12-09 | S01 | Compilación y pruebas con JDK 25 | Alta | La sesión en la nube solo tiene JDK 21; se verificó con `-Djava.version=21`. Lo cubre el job `verificar` de la CI. |
