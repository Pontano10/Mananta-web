---
description: Ejecuta de principio a fin el siguiente slice desbloqueado del backlog (o el indicado)
---
Lee `docs/plan/estado.md` y, en `backlog.md`, solo la sección del *slice*. El *slice* es: $ARGUMENTS
(si está vacío, el primero `pendiente` cuyas dependencias estén `hecho`, en el orden del backlog).

Ejecútalo completo según CLAUDE.md §6, §7 y §10 sin preguntarme salvo decisión irreversible o que solo
yo pueda tomar:

1. Si no existe su ficha en `docs/slices/`, genérala primero como en `/refinar-slice` y sigue.
2. Actualiza la rama con `main`, comprueba árbol limpio y marca el *slice* `en curso` en `backlog.md` y
   `estado.md`.
3. Lee la ficha y solo los ADR y secciones que cita. Haz el STRIDE breve y anota en
   `docs/plan/decisiones-por-defecto.md` lo que decidas por defecto.
4. Implementa la unidad vertical: migración nueva → dominio → API (con permiso declarado) →
   frontend (textos en traducción, accesible, móvil) → auditoría → pruebas.
5. Pruebas obligatorias de la ficha, siempre con **autorización** y **acceso cruzado entre
   entidades**. Compila y ejecuta las pruebas afectadas; corrige hasta verde. Lo no probado, a
   `docs/plan/deuda-pruebas.md`.
6. Cierra: `backlog.md` (`hecho`), `estado.md`, `CHANGELOG.md`, documentación afectada, revisión del
   diff (sin secretos ni datos personales reales).
7. Abre **un PR** para el *slice* y respóndeme en ≤ 10 líneas: qué se hizo, qué se probó y qué no,
   decisiones por defecto y siguiente *slice*.
