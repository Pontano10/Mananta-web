import { inject } from '@angular/core';
import { Router, Routes } from '@angular/router';
import { moduloGuard, permisoGuard } from '../../core/sesion/guardas';

export const RUTAS_GESTION: Routes = [
  {
    path: '',
    title: 'gestion.titulo',
    loadComponent: () => import('./gestion-inicio').then((m) => m.GestionInicioPagina),
  },
  {
    path: 'configuracion',
    title: 'configuracion.titulo',
    canActivate: [permisoGuard('CONFIGURACION:VER')],
    loadComponent: () => import('./configuracion/configuracion').then((m) => m.ConfiguracionPagina),
  },
  {
    path: 'permisos',
    title: 'permisos.titulo',
    canActivate: [permisoGuard('ACCESOS:VER')],
    loadComponent: () => import('./permisos/permisos').then((m) => m.PermisosPagina),
  },
  {
    path: 'usuarios',
    title: 'usuarios.titulo',
    canActivate: [permisoGuard('ACCESOS:VER')],
    loadComponent: () => import('./usuarios/usuarios').then((m) => m.UsuariosPagina),
  },
  {
    path: 'censo',
    canActivate: [permisoGuard('CENSO:VER')],
    children: [
      {
        path: '',
        title: 'censo.titulo',
        loadComponent: () => import('./censo/censo').then((m) => m.CensoPagina),
      },
      {
        path: 'nuevo',
        title: 'censo.ficha.titulo_alta',
        canActivate: [permisoGuard('CENSO:EDITAR')],
        loadComponent: () => import('./censo/ficha-hermano').then((m) => m.FichaHermanoPagina),
      },
      {
        path: 'categorias',
        title: 'catalogos.categorias.titulo',
        loadComponent: () =>
          import('./censo/categorias-cuota').then((m) => m.CategoriasCuotaPagina),
      },
      {
        path: 'importar',
        title: 'censo.importar.titulo',
        canActivate: [permisoGuard('CENSO:EDITAR')],
        loadComponent: () => import('./censo/importar-censo').then((m) => m.ImportarCensoPagina),
      },
      {
        path: 'listados',
        title: 'censo.listados.titulo',
        loadComponent: () => import('./censo/listados-censo').then((m) => m.ListadosCensoPagina),
      },
      {
        path: 'solicitudes',
        title: 'censo.solicitudes.titulo',
        loadComponent: () =>
          import('./censo/solicitudes-cambio').then((m) => m.SolicitudesCambioPagina),
      },
      {
        path: 'solicitudes/:id',
        title: 'censo.solicitudes.detalle_titulo',
        loadComponent: () =>
          import('./censo/solicitud-detalle').then((m) => m.SolicitudDetallePagina),
      },
      {
        path: 'renumerar',
        title: 'censo.renumerar.titulo',
        canActivate: [permisoGuard('CENSO:EDITAR')],
        loadComponent: () => import('./censo/renumerar').then((m) => m.RenumerarPagina),
      },
      {
        path: ':id',
        title: 'censo.ficha.titulo_pagina',
        loadComponent: () => import('./censo/ficha-hermano').then((m) => m.FichaHermanoPagina),
      },
    ],
  },
  {
    path: 'tablon',
    canActivate: [permisoGuard('TABLON:VER')],
    children: [
      {
        path: '',
        title: 'tablon.titulo',
        loadComponent: () => import('./tablon/anuncios').then((m) => m.AnunciosPagina),
      },
      {
        path: 'nuevo',
        title: 'tablon.nuevo',
        canActivate: [permisoGuard('TABLON:EDITAR')],
        loadComponent: () => import('./tablon/anuncio-editor').then((m) => m.AnuncioEditorPagina),
      },
      {
        path: ':id',
        title: 'tablon.anuncio',
        loadComponent: () => import('./tablon/anuncio-editor').then((m) => m.AnuncioEditorPagina),
      },
    ],
  },
  {
    path: 'calendario',
    canActivate: [permisoGuard('CALENDARIO:VER')],
    children: [
      {
        path: '',
        title: 'calendario.titulo',
        loadComponent: () =>
          import('./calendario/calendario').then((m) => m.CalendarioGestionPagina),
      },
      {
        path: 'nuevo',
        title: 'calendario.nuevo',
        canActivate: [permisoGuard('CALENDARIO:EDITAR')],
        loadComponent: () => import('./calendario/evento-editor').then((m) => m.EventoEditorPagina),
      },
      {
        path: ':id',
        title: 'calendario.evento',
        loadComponent: () => import('./calendario/evento-editor').then((m) => m.EventoEditorPagina),
      },
    ],
  },
  {
    path: 'documentos',
    canActivate: [permisoGuard('DOCUMENTOS:VER')],
    children: [
      {
        path: '',
        title: 'documentos.titulo',
        loadComponent: () => import('./documentos/documentos').then((m) => m.DocumentosPagina),
      },
      {
        path: 'nuevo',
        title: 'documentos.subir',
        canActivate: [permisoGuard('DOCUMENTOS:EDITAR')],
        loadComponent: () =>
          import('./documentos/documento-editor').then((m) => m.DocumentoEditorPagina),
      },
      {
        path: ':id',
        title: 'documentos.documento',
        loadComponent: () =>
          import('./documentos/documento-editor').then((m) => m.DocumentoEditorPagina),
      },
    ],
  },
  {
    path: 'secretaria/convocatorias',
    canActivate: [permisoGuard('SECRETARIA:VER')],
    children: [
      {
        path: '',
        title: 'secretaria.convocatorias.titulo',
        loadComponent: () =>
          import('./secretaria/convocatorias').then((m) => m.ConvocatoriasPagina),
      },
      {
        path: 'nueva',
        title: 'secretaria.convocatorias.nueva',
        canActivate: [permisoGuard('SECRETARIA:EDITAR')],
        loadComponent: () => import('./secretaria/convocatoria').then((m) => m.ConvocatoriaPagina),
      },
      {
        path: ':id',
        title: 'secretaria.convocatoria.titulo',
        loadComponent: () => import('./secretaria/convocatoria').then((m) => m.ConvocatoriaPagina),
      },
      {
        path: ':id/asistencia',
        title: 'secretaria.asistencia.titulo',
        loadComponent: () => import('./secretaria/asistencia').then((m) => m.AsistenciaPagina),
      },
    ],
  },
  {
    path: 'secretaria/actas',
    canActivate: [permisoGuard('SECRETARIA:VER')],
    children: [
      {
        path: '',
        title: 'secretaria.actas.titulo',
        loadComponent: () => import('./secretaria/actas').then((m) => m.ActasPagina),
      },
      {
        path: ':id',
        title: 'secretaria.acta.titulo',
        canDeactivate: [(c: { puedeSalir?: () => boolean }) => c.puedeSalir?.() ?? true],
        loadComponent: () => import('./secretaria/acta').then((m) => m.ActaPagina),
      },
    ],
  },
  {
    path: 'secretaria/envios',
    canActivate: [permisoGuard('SECRETARIA:VER')],
    children: [
      {
        path: '',
        title: 'secretaria.envios.titulo',
        loadComponent: () => import('./secretaria/envios').then((m) => m.EnviosPagina),
      },
      {
        path: 'nuevo',
        title: 'secretaria.envios.nuevo',
        canActivate: [permisoGuard('SECRETARIA:EDITAR')],
        loadComponent: () => import('./secretaria/envio-nuevo').then((m) => m.EnvioNuevoPagina),
      },
      {
        path: ':id',
        title: 'secretaria.envios.detalle',
        loadComponent: () => import('./secretaria/envio').then((m) => m.EnvioPagina),
      },
    ],
  },
  {
    path: 'tesoreria',
    canActivate: [permisoGuard('TESORERIA:VER')],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'recibos' },
      {
        path: 'cuotas',
        title: 'tesoreria.cuotas.titulo',
        loadComponent: () => import('./tesoreria/cuotas').then((m) => m.CuotasPagina),
      },
      {
        path: 'recibos',
        title: 'tesoreria.recibos.titulo',
        loadComponent: () => import('./tesoreria/recibos').then((m) => m.RecibosPagina),
      },
      {
        path: 'recibos/:id',
        title: 'tesoreria.detalle.titulo_pagina',
        loadComponent: () => import('./tesoreria/recibo').then((m) => m.ReciboPagina),
      },
      {
        // S35: la morosidad es una pestaña de los informes.
        path: 'morosidad',
        redirectTo: () =>
          inject(Router).createUrlTree(['/gestion/tesoreria/informes'], {
            queryParams: { pestana: 'morosidad' },
          }),
      },
      {
        path: 'informes',
        title: 'tesoreria.informes.titulo',
        loadComponent: () => import('./tesoreria/informes').then((m) => m.InformesPagina),
      },
      {
        path: 'devoluciones',
        title: 'tesoreria.devoluciones.titulo',
        loadComponent: () => import('./tesoreria/devoluciones').then((m) => m.DevolucionesPagina),
      },
      {
        path: 'remesas',
        title: 'tesoreria.remesas.titulo',
        loadComponent: () => import('./tesoreria/remesas').then((m) => m.RemesasPagina),
      },
      {
        path: 'remesas/nueva',
        title: 'tesoreria.remesas.nueva',
        canActivate: [permisoGuard('TESORERIA:EDITAR')],
        loadComponent: () => import('./tesoreria/remesa-nueva').then((m) => m.RemesaNuevaPagina),
      },
      {
        path: 'remesas/:id',
        title: 'tesoreria.remesas.titulo',
        loadComponent: () => import('./tesoreria/remesa').then((m) => m.RemesaPagina),
      },
      {
        path: 'libro',
        title: 'tesoreria.libro.titulo',
        loadComponent: () => import('./tesoreria/libro').then((m) => m.LibroPagina),
      },
      {
        path: 'facturas',
        title: 'tesoreria.facturas.titulo',
        loadComponent: () => import('./tesoreria/facturas').then((m) => m.FacturasPagina),
      },
      {
        path: 'facturas/:id',
        title: 'tesoreria.facturas.detalle',
        loadComponent: () => import('./tesoreria/factura').then((m) => m.FacturaPagina),
      },
      {
        path: 'proveedores',
        title: 'tesoreria.proveedores.titulo',
        loadComponent: () => import('./tesoreria/proveedores').then((m) => m.ProveedoresPagina),
      },
      {
        path: 'cuentas',
        title: 'tesoreria.cuentas.titulo',
        loadComponent: () => import('./tesoreria/cuentas').then((m) => m.CuentasPagina),
      },
      {
        path: 'categorias',
        title: 'tesoreria.categorias.titulo',
        loadComponent: () =>
          import('./tesoreria/categorias').then((m) => m.CategoriasMovimientoPagina),
      },
      {
        path: 'ejercicios',
        title: 'tesoreria.ejercicios.titulo',
        loadComponent: () => import('./tesoreria/ejercicios').then((m) => m.EjerciciosPagina),
      },
      {
        path: 'extraordinarias',
        title: 'tesoreria.extra.titulo',
        loadComponent: () =>
          import('./tesoreria/extraordinarias').then((m) => m.ExtraordinariasPagina),
      },
      {
        path: 'extraordinarias/:id',
        title: 'tesoreria.extra.titulo',
        loadComponent: () =>
          import('./tesoreria/extraordinaria').then((m) => m.ExtraordinariaPagina),
      },
    ],
  },
  {
    path: 'cargos-actos',
    title: 'catalogos.titulo',
    canActivate: [permisoGuard('CONFIGURACION:VER')],
    loadComponent: () => import('./catalogos/catalogos').then((m) => m.CatalogosPagina),
  },
  // Reservas (S36): módulo opcional; solo existe si la entidad lo ha activado (la guarda pide además RESERVAS:VER).
  {
    path: 'reservas',
    canActivate: [moduloGuard('RESERVAS')],
    children: [
      {
        path: '',
        title: 'reservas.espacios.titulo',
        loadComponent: () => import('./reservas/espacios').then((m) => m.EspaciosPagina),
      },
      {
        path: 'solicitudes',
        title: 'reservas.solicitudes.titulo',
        loadComponent: () =>
          import('./reservas/solicitudes').then((m) => m.SolicitudesReservaPagina),
      },
      {
        path: 'espacios/:id',
        title: 'reservas.espacios.detalle_titulo',
        loadComponent: () => import('./reservas/espacio').then((m) => m.EspacioPagina),
      },
    ],
  },
  // Donativos (S41): módulo opcional (la guarda pide además DONATIVOS:VER).
  {
    path: 'donativos',
    canActivate: [moduloGuard('DONATIVOS')],
    children: [
      {
        path: '',
        title: 'donativos.titulo',
        loadComponent: () => import('./donativos/donativos').then((m) => m.DonativosPagina),
      },
      {
        path: 'donantes',
        title: 'donativos.donantes.titulo',
        loadComponent: () => import('./donativos/donantes').then((m) => m.DonantesPagina),
      },
      {
        path: 'certificados',
        title: 'donativos.certificados.titulo',
        loadComponent: () =>
          import('./donativos/certificados').then((m) => m.CertificadosDonativosPagina),
      },
      {
        path: 'modelo-182',
        title: 'donativos.modelo182.titulo',
        loadComponent: () => import('./donativos/modelo-182').then((m) => m.Modelo182Pagina),
      },
    ],
  },
  // Facturación (S43): módulo opcional, además apagado en toda la aplicación mientras no se use.
  {
    path: 'facturacion',
    canActivate: [moduloGuard('FACTURACION')],
    children: [
      {
        path: '',
        title: 'facturacion.titulo',
        loadComponent: () => import('./facturacion/facturas').then((m) => m.FacturasEmitidasPagina),
      },
      {
        path: 'declaracion',
        title: 'facturacion.declaracion.titulo',
        loadComponent: () => import('./facturacion/declaracion').then((m) => m.DeclaracionPagina),
      },
      {
        path: ':id',
        title: 'facturacion.detalle_titulo',
        loadComponent: () => import('./facturacion/factura').then((m) => m.FacturaPagina),
      },
    ],
  },
];
