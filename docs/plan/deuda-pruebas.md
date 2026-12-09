# Deuda de pruebas

Pruebas conocidas que faltan, con su prioridad. Se vacía en cada `/estabilizar`; nada **crítico** puede
quedar aquí antes de un despliegue con datos reales.

| Fecha | Slice | Prueba que falta | Prioridad | Motivo |
|---|---|---|---|---|
| 2026-12-09 | S01 | `docker build` completo en la sesión en la nube | Baja | Maven no confía en el certificado del proxy de la sesión dentro del contenedor. Lo verifica el job `imagen` de la CI (falló por falta de `unzip` en la imagen base; corregido). |
| 2026-12-09 | S01 | Compilación y pruebas con JDK 25 | Alta | La sesión en la nube solo tiene JDK 21; se verificó con `-Djava.version=21`. Lo cubre el job `verificar` de la CI. |
