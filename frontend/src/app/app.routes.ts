import { Routes } from '@angular/router';
import { entidadElegidaGuard, sesionGuard, superAdminGuard } from './core/sesion/guardas';

/**
 * Rutas de primer nivel. Cada área se carga de forma perezosa; `title` es una clave de traducción.
 * Los permisos finos de cada pantalla se conectan en S14 con `permisoGuard`.
 */
export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    title: 'inicio.titulo',
    canActivate: [entidadElegidaGuard],
    loadComponent: () => import('./features/inicio/inicio').then((m) => m.InicioPagina),
  },
  {
    path: 'portal',
    canActivate: [sesionGuard, entidadElegidaGuard],
    loadChildren: () => import('./features/portal/portal.routes').then((m) => m.RUTAS_PORTAL),
  },
  {
    path: 'gestion',
    canActivate: [sesionGuard, entidadElegidaGuard],
    loadChildren: () => import('./features/gestion/gestion.routes').then((m) => m.RUTAS_GESTION),
  },
  {
    path: 'plataforma',
    canActivate: [superAdminGuard],
    loadChildren: () =>
      import('./features/plataforma/plataforma.routes').then((m) => m.RUTAS_PLATAFORMA),
  },
  {
    // Página pública de un enlace de envío (S26): sin sesión ni entidad; el token va en el fragmento.
    path: 'enlace',
    title: 'enlace.titulo',
    loadComponent: () => import('./features/enlace/enlace').then((m) => m.EnlacePagina),
  },
  {
    path: 'elegir-entidad',
    title: 'entidad.elegir_titulo',
    canActivate: [sesionGuard],
    loadComponent: () =>
      import('./features/entidad/elegir-entidad').then((m) => m.ElegirEntidadPagina),
  },
  {
    path: 'sin-permiso',
    title: 'errores.sin_permiso_titulo',
    loadComponent: () => import('./features/errores/sin-permiso').then((m) => m.SinPermisoPagina),
  },
  {
    path: 'error',
    title: 'errores.error_titulo',
    loadComponent: () => import('./features/errores/error').then((m) => m.ErrorPagina),
  },
  {
    path: '**',
    title: 'errores.no_encontrado_titulo',
    loadComponent: () =>
      import('./features/errores/no-encontrado').then((m) => m.NoEncontradoPagina),
  },
];
