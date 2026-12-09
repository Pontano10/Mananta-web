# ADR-0006 · Cifrado en columna de datos sensibles

**Estado:** Aceptada · **Fecha:** 2026-12-09

## Contexto
Mananta guarda DNI, IBAN, teléfonos y direcciones de hermanos, incluidos menores (PREGUNTAS.md,
pregunta 31). Una copia de seguridad o un acceso indebido a la BD no debe exponerlos.

## Decisión
- Cifrado en la aplicación con **AES-256-GCM** mediante un conversor JPA, con IV aleatorio por valor
  y prefijo de versión de clave (`v2:…`).
- Claves fuera de la BD (variables de entorno hoy; Secrets Manager o KMS en AWS), con varias versiones
  y una activa; los datos se re-cifran con la clave activa al guardarse.
- Para buscar por DNI se guarda un **HMAC-SHA256** del valor normalizado con una clave distinta.
- Los listados y búsquedas por nombre no se cifran (se necesitan para ordenar y buscar); su protección
  es el control de acceso y la auditoría.

## Consecuencias
- Sin búsquedas parciales ni ordenación por campos cifrados (aceptable: DNI e IBAN se buscan exactos).
- Perder las claves significa perder esos datos: las claves entran en el plan de copias de seguridad
  con custodia separada.

## Alternativas descartadas
- **pgcrypto en la BD:** la clave viajaría en las consultas y quedaría en logs del servidor de BD.
- **Solo cifrado del disco:** no protege frente a copias de seguridad ni accesos con credenciales de
  BD.
