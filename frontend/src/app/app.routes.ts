import { Routes } from '@angular/router';
import { sesionGuard, superAdminGuard } from './core/sesion/guardas';

/**
 * Rutas de primer nivel. Cada área se carga de forma perezosa; `title` es una clave de traducción.
 * Los permisos finos de cada pantalla se conectan en S14 con `permisoGuard`.
 */
export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    title: 'inicio.titulo',
    loadComponent: () => import('./features/inicio/inicio').then((m) => m.InicioPagina),
  },
  {
    path: 'portal',
    canActivate: [sesionGuard],
    loadChildren: () => import('./features/portal/portal.routes').then((m) => m.RUTAS_PORTAL),
  },
  {
    path: 'gestion',
    canActivate: [sesionGuard],
    loadChildren: () => import('./features/gestion/gestion.routes').then((m) => m.RUTAS_GESTION),
  },
  {
    path: 'plataforma',
    canActivate: [superAdminGuard],
    loadChildren: () =>
      import('./features/plataforma/plataforma.routes').then((m) => m.RUTAS_PLATAFORMA),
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
