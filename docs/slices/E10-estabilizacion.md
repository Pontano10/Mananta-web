# Estabilización de los donativos (E10: S41–S42)

**Rama:** `claude/project-thread-uqcixa` sobre `main` · **Migración `V40`** (pequeña) · **Un PR.**

## Estado de partida (2026-12-22)

- Frontend: lint, 492 pruebas (61 ficheros) y build en verde. Aviso conocido del bundle (646 kB > 600 kB).
- Backend: suite completa con PostgreSQL 18 (Testcontainers); el resultado va al PR.
- Revisores de seguridad, técnico y UX sobre `eabf114..786e5c2`. **Sin acceso cruzado entre entidades ni IDOR**:
  todas las consultas filtran por la entidad de la sesión, claves foráneas compuestas `(entidad_id, id)`, los 12
  endpoints declaran permiso, NIF y domicilio cifrados y fuera de logs y errores, fichero 182 con textos saneados y
  formato comprobado posición a posición (tipos 1 y 2, ISO-8859-1, CR LF), umbral de 250 € y año natural de Madrid
  correctos, rectificación del libro idempotente.

## Alcance propuesto: lo que se corrige

### A. Seguridad y privacidad

1. **Datos del censo sin permiso de Censo** (grave): con DONATIVOS:EDITAR y sin Censo se podía buscar hermanos, darlos
   de alta como donantes y leer así su DNI y domicilio. Buscar hermanos y dar de alta desde un hermano exigen además
   **CENSO:VER** (403 si falta).
2. **Qué ve quien solo tiene VER** (medio, **confirmado por Víctor el 2026-12-22**): hoy VER ve el NIF y el domicilio completos en la
   ficha del donante y puede descargar todos los certificados (con NIF) de golpe. **Propuesta:** con VER, la ficha
   muestra el NIF enmascarado y sin domicilio; descargar certificados (uno o el ZIP) exige EDITAR.
3. **Código postal del donante en claro** (medio): en el hermano va cifrado. Se cifra también en el donante (como el
   del hermano; la localidad sigue en claro, igual que en el censo) y se guarda aparte la provincia (2 cifras), que es
   lo que pide el 182. Los donantes ya guardados se cifran solos al arrancar.
4. **ZIP de certificados** (medio): el límite se comprueba antes de leer nada, con cuota propia (2 por minuto y
   entidad), las líneas de todos los donantes salen de una sola consulta y el certificado individual también limita
   primero.

### B. Corrección

5. **Doble registro** (medio): un doble clic o un reintento creaba dos donativos y dos apuntes. Si llega uno igual
   (mismo donante, fecha, tipo e importe) en los 30 segundos siguientes: `409 donativo_duplicado`. El botón se
   deshabilita mientras guarda.
6. **Año ya declarado** (medio): registrar o anular un donativo de un año cuyo 182 ya se generó cambia la declaración
   sin aviso. Ahora da `409 anio_declarado` y la pantalla pide confirmar («habrá que presentar una sustitutiva»); la
   auditoría lo anota.
7. **Justificante repetido** (menor): un justificante usado para otro año se rechaza; en el mismo año se permite (quien
   perdió el fichero sin presentarlo lo genera otra vez igual, y la revisión ya avisa con `ya_generado`). En el
   historial, «Generar otra vez» rellena el formulario con esa línea.
8. **Importe acumulado de más de 11 cifras** (menor): error de la revisión en vez de un 500.
9. **Primer apellido** (menor): el backend ya lo exigía para una persona física; ahora el formulario también lo marca
   como obligatorio junto al campo.
10. Mensaje propio cuando falta la categoría de sistema «Donativos» (hoy habla de recibos).

### C. Interfaz

11. Errores por campo (`mat-error` traducido) en todos los formularios de E10.
12. Foco al abrir y cerrar formularios y en el aviso de resultado (como en E9).
13. Plurales («1 donativo», «1 donante», «1 registro»); confirmaciones con verbo («Sí, borrar el donante», «Sí,
    archivar», «Sí, recuperar»); la anulación dice que no se puede deshacer; ejemplo de importe bajo el campo.
14. Botón «Buscar» en donantes; motivo junto a «Generar fichero» cuando está deshabilitado; aviso «Configura los datos
    del certificado» cuando falta; incidencias del 182 con enlace a la ficha del donante; «Preparando…» al descargar
    el ZIP; sin separadores sueltos en los datos del certificado.

### D. Pruebas nuevas

Regresión de cada punto, más: anular con el ejercicio cerrado (409 y donativo intacto), dos anulaciones a la vez (una
sola rectificación), frontera 31/12–1/1 en certificados y 182, acceso cruzado en buscar hermanos y en el ZIP, y `HOY`
calculado en cada prueba (no al cargar la clase).

## Fuera de alcance (a `deuda-pruebas.md` o al backlog)

- ZIP en *streaming* y resumen de certificados paginado (hoy, hasta 2.000 donantes en memoria).
- Donantes no residentes (provincia `99` del 182): hoy no se pueden declarar.
- Migraciones con `NOT VALID` / `CONCURRENTLY` para tablas grandes.
- Regla de recurrencia (45 % / 50 %): confirmada en S42, pero cada entidad debe validarla con su gestoría antes de la
  primera campaña, igual que el régimen fiscal.
- Límite a la búsqueda de donantes por NIF exacto (solo dentro de la propia entidad).
