import { Routes } from '@angular/router';

export const RUTAS_PLATAFORMA: Routes = [
  {
    path: '',
    title: 'plataforma.titulo',
    loadComponent: () => import('./plataforma-inicio').then((m) => m.PlataformaInicioPagina),
  },
];
