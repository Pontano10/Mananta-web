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
    path: 'entidades/:id/editar',
    title: 'plataforma.entidades.editar_titulo',
    loadComponent: () =>
      import('./entidades/entidad-formulario').then((m) => m.EntidadFormularioPagina),
  },
];
