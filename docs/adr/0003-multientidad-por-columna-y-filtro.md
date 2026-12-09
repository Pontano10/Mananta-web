# ADR-0003 · Multientidad por columna y filtro común

**Estado:** Aceptada · **Fecha:** 2026-12-09

## Contexto
Varias entidades comparten base de datos. Una fuga de datos entre entidades es el riesgo más grave
del producto. Se propuso *Row Level Security* de PostgreSQL y el responsable prefirió no usarlo
(PREGUNTAS.md, pregunta 6).

## Decisión
- Toda tabla de negocio lleva `entidad_id` con clave foránea e índices que empiezan por `entidad_id`.
- Las entidades JPA de negocio extienden `EntidadScoped`.
- **Filtro de Hibernate** común activado en cada petición con la entidad activa de la sesión, y
  **listener** que rellena y verifica `entidad_id` al escribir.
- La entidad activa sale siempre de la sesión del servidor, validada contra las membresías.
- Acceso a recursos de otra entidad → `404`, igual que un recurso inexistente.
- **Pruebas de acceso cruzado obligatorias** en todo endpoint nuevo (kit común) y regla ArchUnit que
  impide crear entidades de negocio sin `EntidadScoped`.
- Las tareas sin usuario (programadas, webhooks) trabajan entidad a entidad con
  `ContextoEntidad.ejecutarPara(entidadId, …)`, o en modo plataforma explícito y auditado.

## Consecuencias
- Aislamiento garantizado por diseño en una sola capa y verificado por pruebas, sin depender de que
  cada consulta lo recuerde.
- Las consultas nativas SQL saltan el filtro de Hibernate: solo se permiten en repositorios marcados,
  con prueba de acceso cruzado propia.
- Si en el futuro se quiere una segunda barrera, se puede añadir RLS sin cambiar el modelo de datos.

## Alternativas descartadas
- **Base de datos o esquema por entidad:** operación y migraciones mucho más complejas para el
  número de entidades previsto.
- **Filtrar en cada consulta a mano:** un olvido expone datos.
