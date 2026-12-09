/** Quién ve una entrada del menú. La autorización real la hace siempre el backend. */
export type Requisito = 'publico' | 'sesion' | 'superAdmin' | { permiso: string };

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
  { clave: 'menu.plataforma', ruta: '/plataforma', requiere: 'superAdmin' },
];

export interface ContextoMenu {
  autenticado: boolean;
  superAdmin: boolean;
  tienePermiso: (permiso: string) => boolean;
}

export function entradasVisibles(menu: readonly EntradaMenu[], ctx: ContextoMenu): EntradaMenu[] {
  return menu.filter(({ requiere }) => {
    if (requiere === 'publico') return true;
    if (requiere === 'sesion') return ctx.autenticado;
    if (requiere === 'superAdmin') return ctx.superAdmin;
    return ctx.tienePermiso(requiere.permiso);
  });
}
