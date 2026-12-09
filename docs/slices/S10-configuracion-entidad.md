# S10 · Configuración de la entidad

**Épica:** E1 · **Depende de:** S08 · **Estado:** pendiente

## Objetivo
Que el Administrador mantenga los datos y la imagen de su entidad y decida qué módulos opcionales usa.

## Leer antes
ESPECIFICACION §3 (Administrador), §5 (reservas), §7 (donativos, facturación) · S08.

## Alcance
- Incluye:
  - API `/api/entidad/configuracion` (Administrador): ver y editar datos de contacto, logotipo,
    colores, IBAN, acreedor SEPA, inicio de ejercicio y correo de respuesta (`Reply-To`). El tipo de
    entidad y el CIF solo los cambia el SuperAdmin.
  - Migración `entidad_modulo` (`entidad_id`, `modulo`, `activo`): Reservas, Donativos y Facturación
    son opcionales; el resto siempre activos.
  - Interceptor común: un módulo desactivado responde `404` en toda su API.
  - `GET /api/yo` devuelve módulos activos, colores y URL del logotipo.
  - Frontend: pantalla «Configuración» con vista previa de colores; el tema se aplica al cambiar de
    entidad; el menú oculta los módulos desactivados.
  - Auditoría de cada cambio.
- No incluye: perfiles y permisos (S12).

## Pruebas obligatorias
- Solo el Administrador edita (Tesorería o Secretaría → `403`).
- El Administrador no puede cambiar tipo ni CIF.
- Módulo desactivado → `404` en su API y ausente del menú.
- Acceso cruzado: el Administrador de A no puede leer ni editar la configuración de B.

## Hecho cuando
- El Administrador cambia logotipo y colores y los ve aplicados al instante; activar Reservas hace
  aparecer el módulo.
