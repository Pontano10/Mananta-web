import { Route } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { routes } from '../../app.routes';
import { RUTAS_GESTION } from '../../features/gestion/gestion.routes';
import { RUTAS_PLATAFORMA } from '../../features/plataforma/plataforma.routes';
import { MENU, Requisito } from '../../layout/menu';
import { requisitoDeGuarda, superAdminGuard } from './guardas';

/** Requisitos de permiso, de módulo o de SuperAdmin que imponen las guardas de una ruta. */
function requisitos(ruta: Route): Requisito[] {
  return (ruta.canActivate ?? [])
    .map((guarda) => requisitoDeGuarda(guarda))
    .filter((r): r is Requisito => r !== null);
}

/**
 * S14: ninguna pantalla de gestión o de plataforma queda sin guarda, y el menú pide lo mismo que la
 * ruta a la que lleva (no se ve un enlace que acabe en «sin permiso», ni se esconde uno permitido).
 * La autorización real la decide siempre el backend.
 */
describe('Rutas protegidas', () => {
  it('toda pantalla de gestión, salvo la de inicio, exige un permiso o un módulo', () => {
    const sinGuarda = RUTAS_GESTION.filter((r) => r.path !== '' && !r.redirectTo)
      .filter((r) => requisitos(r).length === 0)
      .map((r) => r.path);
    expect(sinGuarda).toEqual([]);
  });

  it('la pantalla de inicio de gestión es la única sin permiso propio (exige sesión en el padre)', () => {
    const inicio = RUTAS_GESTION.find((r) => r.path === '');
    expect(inicio && requisitos(inicio)).toEqual([]);
    const padre = routes.find((r) => r.path === 'gestion');
    expect(padre?.canActivate?.length).toBeGreaterThan(0);
  });

  it('toda la plataforma exige SuperAdmin desde la ruta padre', () => {
    const padre = routes.find((r) => r.path === 'plataforma');
    expect(padre?.canActivate).toContain(superAdminGuard);
    expect(requisitos(padre!)).toEqual(['superAdmin']);
    expect(RUTAS_PLATAFORMA.length).toBeGreaterThan(0);
  });

  it('cada entrada del menú pide lo mismo que la guarda de su pantalla', () => {
    const distintas: string[] = [];
    for (const entrada of MENU) {
      if (!entrada.ruta.startsWith('/gestion/')) continue;
      const path = entrada.ruta.slice('/gestion/'.length);
      const ruta = RUTAS_GESTION.find((r) => r.path === path);
      if (!ruta) {
        distintas.push(`${entrada.ruta}: no existe la ruta`);
        continue;
      }
      const deRuta = requisitos(ruta);
      if (JSON.stringify(deRuta) !== JSON.stringify([entrada.requiere])) {
        distintas.push(
          `${entrada.ruta}: menú ${JSON.stringify(entrada.requiere)} ≠ ruta ${JSON.stringify(deRuta)}`,
        );
      }
    }
    expect(distintas).toEqual([]);
  });

  it('la entrada de plataforma del menú pide SuperAdmin, como su ruta', () => {
    expect(MENU.find((e) => e.ruta === '/plataforma')?.requiere).toBe('superAdmin');
  });

  it('toda pantalla de gestión con guarda tiene su entrada en el menú', () => {
    const conMenu = new Set(MENU.map((e) => e.ruta));
    const sinMenu = RUTAS_GESTION.filter((r) => r.path !== '' && requisitos(r).length > 0)
      .map((r) => `/gestion/${r.path}`)
      .filter((ruta) => !conMenu.has(ruta));
    expect(sinMenu).toEqual([]);
  });
});
