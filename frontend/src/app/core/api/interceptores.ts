import { HttpContextToken, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { Navegador } from '../navegacion/navegador';
import { aErrorApi } from './error-api';

/**
 * Marca una petición cuyo 401 no debe llevar al login (p. ej. comprobar si hay sesión al arrancar:
 * sin sesión, la página pública se muestra igual).
 */
export const SIN_REDIRECCION_401 = new HttpContextToken<boolean>(() => false);

/** Una dirección relativa del mismo origen (`/api/...`), nunca otro dominio. */
function esMismoOrigen(url: string): boolean {
  return url.startsWith('/') && !url.startsWith('//');
}

/**
 * La sesión es una cookie del mismo origen: se envía con credenciales solo a nuestro backend.
 * (El token CSRF lo añade el interceptor nativo de Angular: cookie `XSRF-TOKEN` → cabecera
 * `X-XSRF-TOKEN` en métodos no seguros; ver `app.config.ts`).
 */
export const credencialesInterceptor: HttpInterceptorFn = (peticion, siguiente) =>
  siguiente(esMismoOrigen(peticion.url) ? peticion.clone({ withCredentials: true }) : peticion);

/**
 * Errores comunes: 401 lleva al login, 403 a «sin permiso». Todos los errores siguen su camino
 * como {@link ErrorApi}, con una clave de traducción para mostrarlos.
 */
export const erroresInterceptor: HttpInterceptorFn = (peticion, siguiente) => {
  const navegador = inject(Navegador);
  const router = inject(Router);
  return siguiente(peticion).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse)) return throwError(() => error);
      if (error.status === 401 && !peticion.context.get(SIN_REDIRECCION_401)) {
        navegador.irALogin();
      } else if (error.status === 403) {
        void router.navigateByUrl('/sin-permiso');
      }
      return throwError(() => aErrorApi(error));
    }),
  );
};
