import { Routes } from '@angular/router';

/** Área de plataforma (solo SuperAdmin; la ruta ya lleva `superAdminGuard`). */
export const RUTAS_PLATAFORMA: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'entidades' },
  {
    path: 'entidades',
    title: 'plataforma.entidades.titulo',
    loadComponent: () => import('./entidades/entidades-lista').then((m) => m.EntidadesListaPagina),
  },
  {
    path: 'entidades/nueva',
    title: 'plataforma.entidades.alta_titulo',
    loadComponent: () =>
      import('./entidades/entidad-formulario').then((m) => m.EntidadFormularioPagina),
  },
  {
    path: 'entidades/:id',
    title: 'plataforma.entidades.ficha_titulo',
    loadComponent: () => import('./entidades/entidad-ficha').then((m) => m.EntidadFichaPagina),
  },
  {
    path: 'planes',
    title: 'plataforma.planes.titulo',
    loadComponent: () => import('./planes/planes').then((m) => m.PlanesPagina),
  },
  {
    path: 'suscripciones',
    title: 'plataforma.suscripciones.titulo',
    loadComponent: () => import('./planes/suscripciones').then((m) => m.SuscripcionesPagina),
  },
  {
    path: 'cobros',
    title: 'plataforma.cobros.titulo',
    loadComponent: () => import('./cobros/cobros').then((m) => m.CobrosPagina),
  },
  {
    path: 'cobros/nueva',
    title: 'plataforma.cobros.nueva.titulo',
    loadComponent: () => import('./cobros/nueva-remesa').then((m) => m.NuevaRemesaCobroPagina),
  },
  {
    path: 'cobros/remesas/:id',
    title: 'plataforma.cobros.remesa.titulo_pagina',
    loadComponent: () => import('./cobros/remesa-cobro').then((m) => m.RemesaCobroPagina),
  },
  {
    path: 'entidades/:id/editar',
    title: 'plataforma.entidades.editar_titulo',
    loadComponent: () =>
      import('./entidades/entidad-formulario').then((m) => m.EntidadFormularioPagina),
  },
];
