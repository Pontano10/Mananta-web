# Decisiones de arquitectura (ADR)

| ADR | Decisión | Estado |
|---|---|---|
| [0001](0001-identidad-con-auth-server.md) | auth-server gestiona solo la identidad; membresías y perfiles en Mananta | Aceptada |
| [0002](0002-bff-con-sesion-en-servidor.md) | Patrón BFF con sesión en PostgreSQL; sin tokens en el navegador | Aceptada |
| [0003](0003-multientidad-por-columna-y-filtro.md) | Multientidad por columna `entidad_id` y filtro común, sin RLS | Aceptada |
| [0004](0004-perfiles-y-matriz-de-permisos.md) | Perfiles por entidad y matriz perfil × módulo × nivel | Aceptada |
| [0005](0005-monolito-modular-preparado-para-escalar.md) | Monolito modular sin estado, preparado para AWS | Aceptada |
| [0006](0006-cifrado-de-datos-sensibles.md) | Cifrado en columna de datos personales sensibles | Aceptada |

Formato: contexto, decisión, consecuencias y alternativas descartadas. Una decisión nueva o un cambio
de una existente → un ADR nuevo (los antiguos se marcan como «Sustituida por …», no se borran).
