# S42 · Modelo 182

**Épica:** E10 (la cierra) · **Depende de:** S41 (donantes, donativos y configuración del certificado) ·
**Estado:** hecho

## Objetivo
Que la entidad que active **Donativos** y esté acogida a la Ley 49/2002 (o sea de la Iglesia Católica) saque en
enero, con un botón, el **fichero del modelo 182** del año anterior para presentarlo en la Sede Electrónica de la
AEAT («presentación mediante fichero»), después de ver una **revisión previa** con los avisos y errores que
impedirían presentarlo.

## Leer antes
S41 (donantes con naturaleza, NIF y CP; donativos por año natural; régimen en `donativos_configuracion`) ·
ARQUITECTURA «Donativos (S41)» · S12 (Tesorería edita Donativos; Presidencia lo ve).

## Normativa (comprobada el 2026-12-22)
- **Diseño de registro** de la AEAT para el modelo 182 (Orden EHA/3021/2007, última modificación Orden HAC/1430/2025,
  que solo cambia el texto de la recurrencia, posición 132 del tipo 2). Fichero de texto **ISO-8859-1**, registros de
  **250 posiciones** separados por CR LF: un registro de **tipo 1** (declarante) y uno de **tipo 2** por declarado y
  porcentaje. Alfanuméricos en mayúsculas, alineados a la izquierda y con blancos; numéricos alineados a la derecha y
  con ceros; importes sin signo ni coma (dos últimas cifras = céntimos).
- **Porcentajes de deducción** (art. 19 y 20 de la Ley 49/2002 tras el RDL 6/2023, desde 2024):
  - Persona física: 80 % de los primeros 250 € y 40 % del resto, **45 %** si es **recurrente**. En el 182 se
    consigna `80` si el total del donante en el año es ≤ 250 € y `40`/`45` si lo supera (la AEAT aplica el 80 % a
    los primeros 250 € al hacer la renta).
  - Persona jurídica: 40 %, **50 %** si es recurrente.
  - **Recurrencia** (valor `1`/`2` en la posición 132): donó a la misma entidad en los dos años anteriores con
    importe igual o superior, en cada uno, al del año anterior. La aplicación la calcula como
    `D(año−2) > 0`, `D(año−1) ≥ D(año−2)` y `D(año) ≥ D(año−1)` (quien reduce su donativo pierde el porcentaje
    incrementado).
- Solo se declaran donativos **sin contraprestación** (las cuotas de hermano no son donativos: ya van aparte).
- **A confirmar con la gestoría de cada entidad**: régimen, recurrencia y deducción autonómica (ver decisiones).

## Alcance
- Incluye:
  - **Datos del declarante** en la configuración de Donativos: persona de contacto (apellidos y nombre) y teléfono
    (9 cifras). El NIF y la denominación salen de la entidad (CIF y nombre).
  - **Revisión previa** (`/gestion/donativos/modelo-182`): por año, lista de declarados (nombre, NIF enmascarado,
    provincia, naturaleza, importe dinerario y en especie, porcentaje y recurrencia), totales, **errores** que
    impiden generar el fichero y **avisos** que no lo impiden.
  - **Generar el fichero** `.txt` con número de justificante (13 cifras, empieza por `182`; se propone uno) y tipo
    de declaración: **ordinaria** o **sustitutiva** (con el justificante de la anterior). Cada generación queda en un
    **historial** (fecha, quién, justificante, registros e importe, huella SHA-256 del fichero) y en la auditoría.
- No incluye:
  - Declaración **complementaria** (para corregir se usa la sustitutiva, que reemplaza la anterior entera).
  - Deducción autonómica (posiciones 98–104 en blanco), revocaciones (106–110), clave `B` de actividades
    prioritarias, patrimonios protegidos y partidos políticos (claves C–G).
  - NIF del representante legal de menores de 14 años (posición 27–35): se avisa si el donante es un hermano menor
    de 14 años, pero hay que corregirlo a mano en el programa de la AEAT.
  - Presentación telemática directa a la AEAT (se sube el fichero en la Sede con certificado digital).

## Diseño

### Migración `V39__modelo_182.sql`
- `donativos_configuracion`: columnas `contacto_nombre` (VARCHAR 40) y `contacto_telefono` (VARCHAR 9, 9 cifras).
- `modelo182_generacion` (`id`, `entidad_id`, `anio`, `justificante`, `tipo` ORDINARIA/SUSTITUTIVA,
  `justificante_anterior`, `registros`, `importe`, `sha256`, `generado`, `generado_por`), `CHECK` del justificante
  (`^182[0-9]{10}$`) y del tipo, índice `(entidad_id, anio, generado)`.

### Reglas del fichero (clase `FicheroModelo182`, sin dependencias)
| Registro | Campos que rellena Mananta |
|---|---|
| Tipo 1 | `1`, `182`, ejercicio, NIF entidad, denominación, soporte `T`, teléfono y contacto, justificante, `C`/`S` (solo `S` en sustitutiva), justificante anterior (o ceros), nº de registros tipo 2, importe total, naturaleza del declarante `1`. |
| Tipo 2 | `2`, `182`, ejercicio, NIF entidad, NIF del donante, nombre («APELLIDO1 APELLIDO2 NOMBRE» o razón social), provincia (2 primeras cifras del CP), clave `A`, porcentaje, importe, `X` si es en especie, naturaleza `F`/`J`, recurrencia `1`/`2`. |

- Un registro por donante y tipo (dinerario y en especie por separado, con el mismo porcentaje: el umbral de 250 €
  se mira sobre el total del donante). Solo donativos `VIGENTE`.
- Textos sin tildes ni diéresis (se conservan Ñ y Ç), solo letras, cifras y espacios, truncados a su longitud.

### Validaciones previas
| Tipo | Caso |
|---|---|
| Error | Régimen sin configurar o `NO_ACOGIDA`; entidad sin CIF válido; sin persona de contacto o teléfono; donante sin código postal o con provincia que no existe (01–52); NIF no válido; año anterior a 2024 o futuro; sin donativos. |
| Aviso | Año en curso sin terminar; donante hermano menor de 14 años (falta representante); donante persona física con NIF de entidad (o al revés); ya hay un fichero generado de ese año (lo normal es una sustitutiva). |

Con errores, `POST` responde `422 modelo182_con_errores` con la lista.

### API (módulo `donativos`, bajo `/api/donativos/modelo-182`, 404 con el módulo apagado)
| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /modelo-182?anio=` (revisión previa, historial y justificante propuesto) | `DONATIVOS:VER` | 422 `anio` |
| `POST /modelo-182/{anio}/fichero` (justificante, tipo, anterior) → `.txt` | `DONATIVOS:EDITAR` | 422 `modelo182_con_errores`/validación, 429 |
| `PUT /configuracion` (añade `contactoNombre` y `contactoTelefono`, opcionales) | `DONATIVOS:EDITAR` | como en S41 |

Generar el fichero exige `EDITAR` porque saca los NIF de todos los donantes y es el paso previo a presentarlo; ver
la revisión basta con `VER` (NIF enmascarados). Límite de 10 generaciones por minuto y usuario.

### Frontend
- Cuarta pestaña **Modelo 182** en Donativos: selector de año (por defecto el anterior), errores y avisos, tabla de
  declarados, totales, historial y, con `EDITAR`, formulario de generación (justificante propuesto, ordinaria o
  sustitutiva con el anterior) con botón «Generar fichero». Persona de contacto y teléfono en la configuración del
  certificado. Ayuda con los pasos para presentarlo en la Sede. Textos en `es.json`.

## Pruebas obligatorias
- **Unitarias del fichero:** longitud 250 y CR LF de cada registro, posiciones de cada campo, importes, porcentajes
  (≤ 250 → 80; > 250 → 40/45; jurídica 40/50), recurrencia, especie separada, limpieza de tildes, ISO-8859-1.
- **Autorización:** `PermisosPorEndpointIT` (VER revisa, EDITAR genera). **Módulo apagado:** 404.
- **Acceso cruzado:** B no ve en su revisión ni en su fichero los donativos de A; el historial es por entidad.
- **Validaciones:** `NO_ACOGIDA`, sin contacto, donante sin CP, año < 2024 o futuro, justificante mal formado,
  sustitutiva sin anterior o igual al nuevo, teléfono de 9 cifras; anulados fuera; avisos de menor de 14 años y de
  NIF que no encaja con la naturaleza.
- **Migración** (Testcontainers, PostgreSQL 18).
- **Frontend:** página (carga, vacío, errores, sin botón con solo `VER`) y servicio.

## Amenazas (STRIDE breve)
- **Divulgación:** el fichero lleva NIF en claro: solo con `EDITAR`, no se guarda (solo su huella), sin caché,
  auditado y limitado. La revisión enmascara los NIF.
- **Acceso cruzado:** todas las consultas filtran por la entidad de la sesión.
- **Repudio:** historial y auditoría de cada fichero generado.
- **Manipulación:** el fichero se genera siempre desde los datos; no se edita en la aplicación.

## Decisiones por defecto (confirmadas el 2026-12-22)
1. Clave `A` y naturaleza del declarante `1` para todas las entidades acogidas (Iglesia Católica o Ley 49/2002);
   con `NO_ACOGIDA` no se genera.
2. Porcentajes calculados por la aplicación (80/40/45 y 40/50) y recurrencia con la regla de arriba, contando los
   donativos registrados en Mananta: para que cuente la de años anteriores hay que registrar esos donativos (con
   «ya está en el libro»).
3. Sin deducción autonómica ni representante de menores (se corrige a mano en la AEAT si hace falta).
4. Ordinaria o sustitutiva; sin complementaria.
5. Generar el fichero exige `DONATIVOS:EDITAR`; ver la revisión, `VER`.
6. El fichero no se guarda en Mananta: solo su huella en el historial.

## Hecho cuando
- Con Donativos activado y la entidad acogida, Tesorería rellena contacto y teléfono, revisa el año anterior, ve
  avisos y errores, corrige un CP que faltaba y descarga el fichero, que tiene un registro de tipo 1 y uno de tipo 2
  por donante y tipo, con 250 posiciones cada uno.
- Las pruebas del fichero, autorización, acceso cruzado y validaciones están en verde.
