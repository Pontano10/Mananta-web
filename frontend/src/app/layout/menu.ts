import { ModuloOpcional } from '../core/sesion/yo';

/**
 * Quién ve una entrada del menú. La autorización real la hace siempre el backend. Un módulo opcional
 * sale solo si está activo (S10) y la persona tiene al menos `VER` en él en la matriz (S12).
 */
export type Requisito =
  'publico' | 'sesion' | 'superAdmin' | { permiso: string } | { modulo: ModuloOpcional };

export interface EntradaMenu {
  /** Clave de traducción del texto. */
  clave: string;
  ruta: string;
  requiere: Requisito;
}

/** Menú principal. Las pantallas de cada área añaden sus entradas en sus slices. */
export const MENU: readonly EntradaMenu[] = [
  { clave: 'menu.inicio', ruta: '/', requiere: 'publico' },
  { clave: 'menu.portal', ruta: '/portal', requiere: 'sesion' },
  { clave: 'menu.gestion', ruta: '/gestion', requiere: 'sesion' },
  { clave: 'menu.censo', ruta: '/gestion/censo', requiere: { permiso: 'CENSO:VER' } },
  { clave: 'menu.tablon', ruta: '/gestion/tablon', requiere: { permiso: 'TABLON:VER' } },
  {
    clave: 'menu.calendario',
    ruta: '/gestion/calendario',
    requiere: { permiso: 'CALENDARIO:VER' },
  },
  {
    clave: 'menu.documentos',
    ruta: '/gestion/documentos',
    requiere: { permiso: 'DOCUMENTOS:VER' },
  },
  {
    clave: 'menu.convocatorias',
    ruta: '/gestion/secretaria/convocatorias',
    requiere: { permiso: 'SECRETARIA:VER' },
  },
  {
    clave: 'menu.actas',
    ruta: '/gestion/secretaria/actas',
    requiere: { permiso: 'SECRETARIA:VER' },
  },
  {
    clave: 'menu.envios',
    ruta: '/gestion/secretaria/envios',
    requiere: { permiso: 'SECRETARIA:VER' },
  },
  {
    clave: 'menu.tesoreria',
    ruta: '/gestion/tesoreria',
    requiere: { permiso: 'TESORERIA:VER' },
  },
  { clave: 'menu.reservas', ruta: '/gestion/reservas', requiere: { modulo: 'RESERVAS' } },
  { clave: 'menu.donativos', ruta: '/gestion/donativos', requiere: { modulo: 'DONATIVOS' } },
  { clave: 'menu.facturacion', ruta: '/gestion/facturacion', requiere: { modulo: 'FACTURACION' } },
  {
    clave: 'menu.configuracion',
    ruta: '/gestion/configuracion',
    requiere: { permiso: 'CONFIGURACION:VER' },
  },
  {
    clave: 'menu.usuarios',
    ruta: '/gestion/usuarios',
    requiere: { permiso: 'ACCESOS:VER' },
  },
  {
    clave: 'menu.permisos',
    ruta: '/gestion/permisos',
    requiere: { permiso: 'ACCESOS:VER' },
  },
  {
    clave: 'menu.cargos_actos',
    ruta: '/gestion/cargos-actos',
    requiere: { permiso: 'CONFIGURACION:VER' },
  },
  { clave: 'menu.plataforma', ruta: '/plataforma', requiere: 'superAdmin' },
];

export interface ContextoMenu {
  autenticado: boolean;
  superAdmin: boolean;
  tienePermiso: (permiso: string) => boolean;
  moduloActivo: (modulo: ModuloOpcional) => boolean;
}

export function entradasVisibles(menu: readonly EntradaMenu[], ctx: ContextoMenu): EntradaMenu[] {
  return menu.filter(({ requiere }) => {
    if (requiere === 'publico') return true;
    if (requiere === 'sesion') return ctx.autenticado;
    if (requiere === 'superAdmin') return ctx.superAdmin;
    if ('modulo' in requiere) {
      return (
        ctx.autenticado &&
        ctx.moduloActivo(requiere.modulo) &&
        ctx.tienePermiso(`${requiere.modulo}:VER`)
      );
    }
    return ctx.tienePermiso(requiere.permiso);
  });
}
