import { ModuloOpcional } from '../core/sesion/yo';
import { ContextoMenu, MENU, entradasVisibles } from './menu';

const sinNada = { tienePermiso: () => false, moduloActivo: () => false };

const rutas = (ctx: ContextoMenu) => entradasVisibles(MENU, ctx).map((e) => e.ruta);

describe('Menú principal', () => {
  it('sin sesión solo se ve lo público', () => {
    expect(rutas({ autenticado: false, superAdmin: false, ...sinNada })).toEqual(['/']);
  });

  it('con sesión se ven el portal y la gestión, pero no la plataforma', () => {
    expect(rutas({ autenticado: true, superAdmin: false, ...sinNada })).toEqual([
      '/',
      '/portal',
      '/gestion',
    ]);
  });

  it('el SuperAdmin ve la plataforma', () => {
    expect(rutas({ autenticado: true, superAdmin: true, ...sinNada })).toContain('/plataforma');
  });

  it('una entrada con permiso solo se ve si se tiene', () => {
    const menu = [{ clave: 'x', ruta: '/tesoreria', requiere: { permiso: 'TESORERIA:VER' } }];
    const ctx = { autenticado: true, superAdmin: false, moduloActivo: () => false };
    expect(entradasVisibles(menu, { ...ctx, tienePermiso: () => false })).toEqual([]);
    expect(
      entradasVisibles(menu, { ...ctx, tienePermiso: (p) => p === 'TESORERIA:VER' }),
    ).toHaveLength(1);
  });

  it('la configuración solo la ve quien tiene el permiso (el Administrador)', () => {
    const ctx = { autenticado: true, superAdmin: false, moduloActivo: () => false };
    expect(rutas({ ...ctx, tienePermiso: () => false })).not.toContain('/gestion/configuracion');
    expect(rutas({ ...ctx, tienePermiso: (p) => p === 'CONFIGURACION:VER' })).toContain(
      '/gestion/configuracion',
    );
  });

  it('un módulo opcional desactivado no sale en el menú y activado sí', () => {
    const ctx = { autenticado: true, superAdmin: false, tienePermiso: () => true };
    const activos =
      (...m: ModuloOpcional[]) =>
      (x: ModuloOpcional) =>
        m.includes(x);
    expect(rutas({ ...ctx, moduloActivo: activos() })).not.toContain('/gestion/reservas');
    const conReservas = rutas({ ...ctx, moduloActivo: activos('RESERVAS') });
    expect(conReservas).toContain('/gestion/reservas');
    expect(conReservas).not.toContain('/gestion/donativos');
    expect(conReservas).not.toContain('/gestion/facturacion');
  });

  it('sin sesión no se ven módulos aunque el contexto diga que están activos', () => {
    expect(
      rutas({
        autenticado: false,
        superAdmin: false,
        tienePermiso: () => false,
        moduloActivo: () => true,
      }),
    ).toEqual(['/']);
  });

  it('un módulo opcional activo solo sale con permiso de verlo en la matriz', () => {
    const ctx = { autenticado: true, superAdmin: false, moduloActivo: () => true };
    expect(rutas({ ...ctx, tienePermiso: () => false })).not.toContain('/gestion/reservas');
    const soloReservas = rutas({ ...ctx, tienePermiso: (p) => p === 'RESERVAS:VER' });
    expect(soloReservas).toContain('/gestion/reservas');
    expect(soloReservas).not.toContain('/gestion/donativos');
  });

  it('los permisos solo los ve quien tiene Accesos', () => {
    const ctx = { autenticado: true, superAdmin: false, moduloActivo: () => false };
    expect(rutas({ ...ctx, tienePermiso: () => false })).not.toContain('/gestion/permisos');
    expect(rutas({ ...ctx, tienePermiso: (p) => p === 'ACCESOS:VER' })).toContain(
      '/gestion/permisos',
    );
  });
});
