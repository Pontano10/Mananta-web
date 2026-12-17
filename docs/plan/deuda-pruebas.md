# Deuda de pruebas

Pruebas conocidas que faltan, con su prioridad. Se vacía en cada `/estabilizar`; nada **crítico** puede
quedar aquí antes de un despliegue con datos reales.

| Fecha | Slice | Prueba que falta | Prioridad | Motivo |
|---|---|---|---|---|
| 2026-12-09 | S01 | `docker build` completo en la sesión en la nube | Baja | Maven no confía en el certificado del proxy de la sesión dentro del contenedor. Lo verifica el job `imagen` de la CI (falló por falta de `unzip` en la imagen base; corregido). |
| 2026-12-09 | S01 | Compilación y pruebas con JDK 25 | Alta | La sesión en la nube solo tiene JDK 21; se verificó con `-Djava.version=21`. Lo cubre el job `verificar` de la CI. |
| 2026-12-09 | S03 | `scripts/dev.sh` tal cual en la sesión en la nube | Baja | La compilación de auth-server dentro de Docker no confía en el proxy. Rodeo probado el 2026-12-14: compilar el JAR en un contenedor Maven con el almacén de certificados del anfitrión y levantar con `up --no-build`; así `dev-comprobar.sh --backend` pasa entero. En un equipo normal y en la CI `entorno-dev.yml` funciona sin rodeos. |
| 2026-12-09 | S03 | `scripts/dev.ps1` en Windows | Media | No hay PowerShell en la sesión. Pendiente de probar en un equipo Windows. |
| 2026-12-09 | S02 | Navegación con un lector de pantalla real (NVDA, VoiceOver o TalkBack) | Media | Cubierto de forma automática con axe-core, roles y nombres accesibles y pruebas de teclado; falta una pasada manual con lector de pantalla. |
| 2026-12-10 | S04 | Back-Channel Logout enviado por el auth-server real | Media | auth-server solo lo envía por HTTPS a una IP autorizada. Probado con tokens firmados por el servidor simulado; se prueba de verdad al desplegar (S45). |
| 2026-12-10 | S04 | Login, «Salir» y sesión caducada en un navegador real contra el backend | Media | Las e2e del frontend simulan `/api/yo` y `/api/salir`; el backend se prueba con MockMvc. Falta una pasada manual en `http://localhost:4200`. |
| 2026-12-10 | S05 | Cambio de entidad en un navegador real contra el backend | Media | Backend probado con MockMvc y PostgreSQL 18 real (Testcontainers); frontend con e2e que simulan `/api/yo` y `/api/yo/entidad-activa`. Falta una pasada manual en `http://localhost:4200` con dos entidades. |
| 2026-12-10 | S05 | Prueba con JDK 25 del filtro de Hibernate y del kit | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-11 | S07 | Correo de prueba visto en Mailpit del entorno `deploy/dev` con el backend real (`POST /api/dev/correo-prueba`) | Media | En dev no hay entidades hasta S08 (el endpoint responde `409 sin_entidad_activa`). Probado con Mailpit y SeaweedFS reales en Testcontainers (`CorreoPruebaDevIT`, `CorreoIT`, `FicherosIT`). Añadirlo a `scripts/dev-comprobar.sh --backend` en S08. |
| 2026-12-11 | S07 | Envío real con SMTP con STARTTLS y autenticación, y S3 de AWS | Media | Probado con Mailpit (sin TLS) y SeaweedFS. Se prueba al desplegar (S45). |
| 2026-12-11 | S07 | Compilación y pruebas de S07 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-11 | S06 | Usuario de BD de la aplicación sin permisos de `UPDATE`/`DELETE`/`TRUNCATE` sobre `auditoria` | Media | Hoy lo impiden los disparadores (probado en `AuditoriaIT`). El `REVOKE` al rol de la aplicación se hace al preparar el despliegue (S45). |
| 2026-12-11 | S06 | Logs JSON (ECS) en `prod` con el campo `peticion` | Baja | Solo configuración (`application-prod.yaml`); el MDC y la ausencia de cabeceras sí están probados (`FiltroPeticionIT`). Comprobarlo al arrancar la imagen en S45. |
| 2026-12-11 | S06 | Compilación y pruebas de S06 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-14 | S09 | Webhook enviado por el auth-server real | Media | auth-server solo lo envía por HTTPS a una IP autorizada; probado con avisos firmados por las pruebas (`EventosAuthIT`). Se prueba al desplegar (S45). |
| 2026-12-14 | S09 | Compilación y pruebas de S09 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-14 | S11 | Actos que la migración `V10` da a las entidades que ya existían | Baja | Las pruebas crean sus entidades después de las migraciones; el alta nueva sí está probada (`EntidadesPlataformaIT`). Comprobarlo con `scripts/dev-comprobar.sh` sobre una base con entidades de S08–S10. |
| 2026-12-14 | S11 | Compilación y pruebas de S11 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-15 | S17 | Categorías que la migración `V15` da a las entidades y hermanos que ya existían | Baja | Las pruebas crean sus entidades después de las migraciones (las categorías se crean al dar de alta la entidad o, si faltan, al pedirlas); el relleno de `V15` no se prueba con datos previos. Comprobarlo con `scripts/dev-comprobar.sh` sobre una base de S16. |
| 2026-12-15 | S17 | Compilación y pruebas de S17 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-15 | S17 | Caracteres admitidos en la referencia del mandato por el banco de la primera entidad | Media | Se usa el juego reducido que acepta cualquier banco español; confirmarlo con el banco antes de la primera remesa (S30). |
| 2026-12-15 | S18 | Compilación y pruebas de S18 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-15 | S18 | Ficheros reales de Excel y LibreOffice (no generados por las pruebas) | Media | Las pruebas generan los `.xlsx` con la misma librería; probar a mano con un Excel guardado por Microsoft Excel y otro por LibreOffice antes de la primera carga real. |
| 2026-12-15 | S19 | Compilación y pruebas de S19 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-15 | S19 | Impresión real de las etiquetas en una hoja APLI 01273 (o equivalente) | Media | Las pruebas comprueban posiciones y saltos de hoja leyendo el PDF; imprimir una hoja de prueba antes del primer envío para ajustar márgenes si la impresora los desplaza. |
| 2026-12-15 | S19 | Filtro de antigüedad con fechas de 29 de febrero | Baja | `age()` de PostgreSQL y `Period` de Java cuentan los años igual por diseño, pero no hay prueba de integración con un 29 de febrero. |
| 2026-12-15 | S21 | Botones de formato del editor de texto (negrita, listas, enlace) en un navegador real | Baja | jsdom no implementa `execCommand`: las pruebas unitarias cubren la barra, el saneado y el campo del enlace, y el e2e escribe texto en el editor, pero ningún e2e pulsa los botones de formato. El servidor sanea siempre lo que llegue. |
| 2026-12-16 | S26 | Compilación y pruebas de S26 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-16 | S26 | Entrega real del correo con el enlace (Mailpit/SMTP) y apertura desde un cliente de correo | Media | Las pruebas leen el token del outbox (`correo_saliente`); no hay prueba de extremo a extremo con el SMTP real. Probar a mano con Mailpit en `deploy/dev` y con un cliente de correo que reescriba enlaces. |
| 2026-12-16 | S26 | El flujo de gestión (nuevo envío, revocar, reenviar) no tiene e2e de Playwright | Baja | Lo cubren las pruebas unitarias de componentes y las de integración del backend; el e2e solo cubre la página pública `/enlace`. |
| 2026-12-16 | S29 | Compilación y pruebas de S29 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-16 | S29 | El PDF del recibo con logotipo real no tiene prueba automática | Baja | Se prueba con y sin entidad sin logotipo; la composición del membrete con imagen la cubren las pruebas del acta (S25). |
| 2026-12-16 | S30 | Compilación y pruebas de S30 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-16 | S30 | Fichero pain.008 aceptado por el banco real de la entidad (caracteres, versión y antelación, D-4) | Alta | Valida contra el XSD oficial ISO 20022; falta subir una remesa de prueba a la banca electrónica antes del primer cobro real. |
| 2026-12-16 | S30 | Relación de cargos en Excel abierta con Excel o LibreOffice reales | Baja | Las pruebas comprueban que se genera un `.xlsx` y un PDF; no se abren con programas reales. |
