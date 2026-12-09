# S08 · Alta y gestión de entidades (SuperAdmin)

**Épica:** E1 · **Depende de:** S05, S06 · **Estado:** pendiente

## Objetivo
Que el SuperAdmin dé de alta corporaciones y cofradías, las configure y controle su estado.

## Leer antes
ESPECIFICACION §2 y §4 · ARQUITECTURA §3 (rol `superadmin`) · ADR-0004.

## Alcance
- Incluye:
  - Migración que amplía `entidad`: `cif`, `direccion`, `localidad`, `provincia`, `codigo_postal`,
    `telefono`, `email_contacto`, `logo_fichero_id`, `color_primario`, `color_secundario`, `iban`
    (cifrado), `acreedor_sepa_id`, `inicio_ejercicio` (mes y día), `fin_prueba`, `motivo_estado`.
  - API `@SoloSuperAdmin` bajo `/api/plataforma/entidades`: listar (paginado y con búsqueda), ver,
    crear, editar, cambiar estado (`PRUEBA`, `ACTIVA`, `SOLO_LECTURA`, `SUSPENDIDA`) con motivo, subir
    logotipo.
  - Al crear: perfiles base (Administrador, Presidencia o Cofrade Mayor según el tipo, Tesorería,
    Secretaría, Hermano) y cargos predefinidos del tipo (catálogo provisional hasta S11).
  - Validaciones: CIF/NIF español, IBAN (ISO 13616), identificador de acreedor SEPA (formato español
    `ESxxZZZ…` con dígitos de control), colores hexadecimales con contraste suficiente sobre blanco.
  - Efecto de los estados en todo el sistema: `SUSPENDIDA` → nadie de la entidad entra
    (`403 entidad_suspendida`); `SOLO_LECTURA` → toda escritura devuelve
    `409 entidad_solo_lectura` (interceptor común, no en cada servicio).
  - Frontend `/plataforma/entidades`: listado, ficha y formulario de alta y edición.
  - Auditoría de altas, cambios de datos y de estado.
- No incluye: alta del Administrador (S09), planes y cobro (E9).

## Pruebas obligatorias
- Un usuario sin rol `superadmin` → `403` en toda la API de plataforma.
- Validaciones de CIF, IBAN, acreedor SEPA y colores.
- `SUSPENDIDA` y `SOLO_LECTURA` se aplican a un endpoint de escritura y a uno de lectura de ejemplo.
- Crear una entidad genera sus perfiles base y cargos del tipo.

## Amenazas (STRIDE breve)
- Elevación: rol `superadmin` falsificado → solo se acepta del token validado en el login (no de
  la BD de Mananta ni del navegador).
- Repudio: cambios de estado sin motivo → motivo obligatorio y auditado.

## Hecho cuando
- El SuperAdmin crea una corporación y una cofradía desde la interfaz, y la suspensión impide entrar a
  sus miembros.
