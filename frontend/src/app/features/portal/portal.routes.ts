import { Routes } from '@angular/router';

export const RUTAS_PORTAL: Routes = [
  {
    path: '',
    title: 'portal.titulo',
    loadComponent: () => import('./portal-inicio').then((m) => m.PortalInicioPagina),
  },
];
