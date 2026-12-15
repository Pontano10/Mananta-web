import { Routes } from '@angular/router';

/** Portal del hermano (S20): solo exige sesión y entidad; lo que ve lo decide el servidor. */
export const RUTAS_PORTAL: Routes = [
  {
    path: '',
    title: 'portal.titulo',
    loadComponent: () => import('./portal-inicio').then((m) => m.PortalInicioPagina),
  },
  {
    path: 'mis-datos',
    title: 'portal.mis_datos.titulo',
    loadComponent: () => import('./mis-datos').then((m) => m.MisDatosPagina),
  },
  {
    path: 'familia/:id',
    title: 'portal.familia.titulo',
    loadComponent: () => import('./dependiente').then((m) => m.DependientePagina),
  },
  {
    path: 'solicitud',
    title: 'portal.solicitud.titulo',
    loadComponent: () => import('./solicitud-cambio').then((m) => m.SolicitudCambioPagina),
  },
];
