import { Routes } from '@angular/router';

export const RUTAS_GESTION: Routes = [
  {
    path: '',
    title: 'gestion.titulo',
    loadComponent: () => import('./gestion-inicio').then((m) => m.GestionInicioPagina),
  },
];
