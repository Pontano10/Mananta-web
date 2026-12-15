import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, from, switchMap, throwError } from 'rxjs';
import { Navegador } from '../navegacion/navegador';
import { SesionService } from '../sesion/sesion.service';
import { SIN_REDIRECCION_401 } from './contexto';
import { aErrorApi } from './error-api';

export { SIN_REDIRECCION_401 } from './contexto';

/** Una dirección relativa del mismo origen (`/api/...`), nunca otro dominio. */
function esMismoOrigen(url: string): boolean {
  return url.startsWith('/') && !url.startsWith('//');
}

/** El cambio de entidad gestiona sus propios errores en la pantalla que lo pide. */
function esCambioDeEntidad(url: string): boolean {
  return url === '/api/yo/entidad-activa';
}

/**
 * La sesión es una cookie del mismo origen: se envía con credenciales solo a nuestro backend.
 * (El token CSRF lo añade el interceptor nativo de Angular: cookie `XSRF-TOKEN` → cabecera
 * `X-XSRF-TOKEN` en métodos no seguros; ver `app.config.ts`).
 */
export const credencialesInterceptor: HttpInterceptorFn = (peticion, siguiente) =>
  siguiente(esMismoOrigen(peticion.url) ? peticion.clone({ withCredentials: true }) : peticion);

/** Errores que significan que la entidad activa ya no sirve: hay que elegir otra (S05). */
const SIN_ENTIDAD_VALIDA = new Set(['entidad_suspendida', 'sin_entidad_activa']);

/**
 * 403 de una regla de negocio sobre una acción concreta (S13): la persona sí puede usar la pantalla,
 * así que el mensaje se muestra en ella en lugar de llevarla a «sin permiso».
 */
const PROHIBIDO_EN_SITIO = new Set(['solo_administrador']);

/**
 * Errores comunes: 401 lleva al login; una entidad suspendida o sin elegir, a elegir entidad (tras
 * recargar la sesión); otro 403, a «sin permiso» tras recargar los permisos. Todos los errores siguen su camino como
 * {@link ErrorApi}, con una clave de traducción para mostrarlos.
 */
export const erroresInterceptor: HttpInterceptorFn = (peticion, siguiente) => {
  const navegador = inject(Navegador);
  const router = inject(Router);
  const sesion = inject(SesionService);
  const manejar = (error: HttpErrorResponse) => {
    const errorApi = aErrorApi(error);
    if (error.status === 401 && !peticion.context.get(SIN_REDIRECCION_401)) {
      navegador.irALogin();
    } else if (SIN_ENTIDAD_VALIDA.has(errorApi.codigo) && !esCambioDeEntidad(peticion.url)) {
      void sesion.recargar().then(() => router.navigateByUrl('/elegir-entidad'));
    } else if (
      error.status === 403 &&
      !esCambioDeEntidad(peticion.url) &&
      !PROHIBIDO_EN_SITIO.has(errorApi.codigo)
    ) {
      // La matriz o los perfiles pueden haber cambiado mientras la persona trabajaba (S14): se
      // recargan los permisos para que el menú y los botones se ajusten.
      void sesion.recargar().then(() => router.navigateByUrl('/sin-permiso'));
    }
    return throwError(() => errorApi);
  };
  return siguiente(peticion).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse)) return throwError(() => error);
      // Las descargas piden un Blob: su error también llega como Blob y hay que leerlo (S19).
      if (error.error instanceof Blob) return from(conCuerpoLeido(error)).pipe(switchMap(manejar));
      return manejar(error);
    }),
  );
};

/** El mismo error con el cuerpo JSON leído del Blob, o tal cual si no es JSON. */
async function conCuerpoLeido(error: HttpErrorResponse): Promise<HttpErrorResponse> {
  const blob = error.error as Blob;
  if (!blob.type.includes('json')) return error;
  try {
    const cuerpo: unknown = JSON.parse(await blob.text());
    return new HttpErrorResponse({
      error: cuerpo,
      headers: error.headers,
      status: error.status,
      statusText: error.statusText,
      url: error.url ?? undefined,
    });
  } catch {
    return error;
  }
}
