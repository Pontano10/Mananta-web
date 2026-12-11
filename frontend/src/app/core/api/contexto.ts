import { HttpContextToken } from '@angular/common/http';

/**
 * Marca una petición cuyo 401 no debe llevar al login (p. ej. comprobar si hay sesión al arrancar:
 * sin sesión, la página pública se muestra igual).
 */
export const SIN_REDIRECCION_401 = new HttpContextToken<boolean>(() => false);
