# S11 · Terminología, cargos y actos por tipo

**Épica:** E1 · **Depende de:** S08 · **Estado:** pendiente

## Objetivo
Que cada entidad hable su propio idioma: «cuartel» o «casa hermandad», «Presidencia» o «Cofrade
Mayor», sus cargos y sus actos, sin escribir esos textos fijos en ninguna pantalla.

## Leer antes
ESPECIFICACION §2 y §11 (D-1) · PREGUNTAS_2 preguntas 1 y 2.

## Alcance
- Incluye:
  - Catálogo por tipo en código y migración de datos semilla:
    - Sede: `CORPORACION` → «cuartel»; `COFRADIA` → «casa hermandad».
    - Perfil de presidencia: «Presidencia» / «Cofrade Mayor».
    - Cargos predefinidos (editables y borrables por la entidad):
      - Corporación: Vicepresidencia 1.ª, Vicepresidencia 2.ª, Ecónomo, Responsable de figuras,
        Mantenimiento del cuartel, Jefe de barra, Protocolo, Vocal.
      - Cofradía: Vicecofrade, Prioste, Fiscal, Hermano Mayor, Teniente de Hermano Mayor, Mayordomía,
        Camarería, Vocal.
    - Actos propios: tabla `tipo_acto` por entidad con valores iniciales del tipo. Mientras D-1 no se
      resuelva, se crean genéricos («Reunión de junta», «Asamblea general», «Culto», «Salida
      procesional», «Convivencia») y la entidad los edita.
  - El texto de cada término sale de los ficheros de traducción con clave por tipo
    (`termino.sede.CORPORACION`), y la entidad puede personalizar el nombre de la sede.
  - `GET /api/yo` incluye la terminología resuelta; *pipe* `termino` en Angular.
  - Comprobación automática (script en CI) que falla si una plantilla o un fichero de traducción
    genérico contiene «cuartel», «casa hermandad» o «cofrade mayor» fuera de las claves por tipo.
  - Pantalla del Administrador para editar cargos y actos.
- No incluye: matriz de permisos de los cargos (S12).

## Pruebas obligatorias
- Una corporación y una cofradía nuevas reciben sus cargos y actos.
- Editar un cargo o acto en A no afecta a B (acceso cruzado).
- El script de CI detecta un término fijo de prueba.

## Hecho cuando
- La misma pantalla muestra «cuartel» en una corporación y «casa hermandad» en una cofradía.
