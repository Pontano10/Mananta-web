# Fichas de *slice*

Cada fichero `Sxx-nombre.md` es el **prompt de trabajo** de un *slice* del [backlog](../../backlog.md).
Se ejecuta con `/siguiente-slice Sxx` (o sin argumento, para el siguiente desbloqueado).

Las fichas de las épicas E0 y E1 están escritas. Las demás se generan con `/refinar-slice Sxx` justo
antes de implementarlas, para que recojan lo aprendido en los *slices* anteriores.

## Plantilla

```markdown
# Sxx · Título

**Épica:** Ex · **Depende de:** … · **Estado:** pendiente

## Objetivo
Qué valor aporta, en una o dos frases.

## Leer antes
Documentos y secciones concretas (ESPECIFICACION §, ARQUITECTURA §, ADR).

## Alcance
- Incluye: …
- No incluye: …

## Diseño
Modelo de datos (migración), API (método, ruta, permiso, códigos de error), frontend (pantallas,
rutas), integraciones.

## Pruebas obligatorias
Autorización, acceso cruzado entre entidades, validaciones, casos límite, migración.

## Amenazas (STRIDE breve)
Lo que puede salir mal y cómo se evita.

## Hecho cuando
Criterios verificables.
```
