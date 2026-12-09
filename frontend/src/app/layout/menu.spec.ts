import { MENU, entradasVisibles } from './menu';

const rutas = (ctx: Parameters<typeof entradasVisibles>[1]) =>
  entradasVisibles(MENU, ctx).map((e) => e.ruta);

describe('Menú principal', () => {
  it('sin sesión solo se ve lo público', () => {
    expect(rutas({ autenticado: false, superAdmin: false, tienePermiso: () => false })).toEqual([
      '/',
    ]);
  });

  it('con sesión se ven el portal y la gestión, pero no la plataforma', () => {
    expect(rutas({ autenticado: true, superAdmin: false, tienePermiso: () => false })).toEqual([
      '/',
      '/portal',
      '/gestion',
    ]);
  });

  it('el SuperAdmin ve la plataforma', () => {
    expect(rutas({ autenticado: true, superAdmin: true, tienePermiso: () => false })).toContain(
      '/plataforma',
    );
  });

  it('una entrada con permiso solo se ve si se tiene', () => {
    const menu = [{ clave: 'x', ruta: '/tesoreria', requiere: { permiso: 'TESORERIA:VER' } }];
    const ctx = { autenticado: true, superAdmin: false };
    expect(entradasVisibles(menu, { ...ctx, tienePermiso: () => false })).toEqual([]);
    expect(
      entradasVisibles(menu, { ...ctx, tienePermiso: (p) => p === 'TESORERIA:VER' }),
    ).toHaveLength(1);
  });
});
