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
    path: 'privacidad',
    title: 'portal.privacidad.titulo',
    loadComponent: () => import('./privacidad').then((m) => m.PrivacidadPortalPagina),
  },
  {
    path: 'familia/:id',
    title: 'portal.familia.titulo',
    loadComponent: () => import('./dependiente').then((m) => m.DependientePagina),
  },
  {
    path: 'tablon',
    title: 'portal.tablon.titulo',
    loadComponent: () => import('./tablon').then((m) => m.TablonPortalPagina),
  },
  {
    path: 'tablon/:id',
    title: 'portal.tablon.anuncio',
    loadComponent: () => import('./anuncio').then((m) => m.AnuncioPortalPagina),
  },
  {
    path: 'calendario',
    title: 'portal.calendario.titulo',
    loadComponent: () => import('./calendario').then((m) => m.CalendarioPortalPagina),
  },
  {
    path: 'calendario/:id',
    title: 'portal.calendario.evento',
    loadComponent: () => import('./evento').then((m) => m.EventoPortalPagina),
  },
  {
    path: 'documentos',
    title: 'portal.documentos.titulo',
    loadComponent: () => import('./documentos').then((m) => m.DocumentosPortalPagina),
  },
  {
    path: 'convocatorias',
    title: 'portal.convocatorias.titulo',
    loadComponent: () => import('./convocatorias').then((m) => m.ConvocatoriasPortalPagina),
  },
  {
    path: 'convocatorias/:id',
    title: 'portal.convocatorias.convocatoria',
    loadComponent: () => import('./convocatoria').then((m) => m.ConvocatoriaPortalPagina),
  },
  {
    path: 'recibos',
    title: 'portal.recibos.titulo',
    loadComponent: () => import('./recibos').then((m) => m.RecibosPortalPagina),
  },
  {
    path: 'recibos/:id',
    title: 'portal.recibos.recibo',
    loadComponent: () => import('./recibo').then((m) => m.ReciboPortalPagina),
  },
  {
    path: 'reservas',
    title: 'portal.reservas.titulo',
    loadComponent: () => import('./reservas').then((m) => m.ReservasPortalPagina),
  },
  {
    path: 'reservas/nueva',
    title: 'portal.reservas.nueva',
    loadComponent: () => import('./reserva-nueva').then((m) => m.ReservaNuevaPagina),
  },
  {
    path: 'solicitud',
    title: 'portal.solicitud.titulo',
    loadComponent: () => import('./solicitud-cambio').then((m) => m.SolicitudCambioPagina),
  },
];
