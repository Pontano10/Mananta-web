import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Navegador } from '../navegacion/navegador';
import { SesionService } from './sesion.service';
import { ModuloOpcional } from './yo';

// Nota: `inject()` solo funciona antes del primer `await`; por eso cada guarda obtiene todo al
// principio (la prueba «sesionGuard sin sesión lleva al login» lo comprueba).

/** Exige sesión; sin ella, lleva al login del BFF. */
export const sesionGuard: CanActivateFn = async () => {
  const sesion = inject(SesionService);
  const navegador = inject(Navegador);
  const yo = await sesion.asegurarCargada();
  if (yo) return true;
  navegador.irALogin();
  return false;
};

/**
 * Con varias entidades y ninguna activa, lleva a elegir una antes de seguir (S05). No bloquea a quien
 * no tiene sesión: la página de inicio es pública.
 */
export const entidadElegidaGuard: CanActivateFn = async () => {
  const sesion = inject(SesionService);
  const router = inject(Router);
  await sesion.asegurarCargada();
  return sesion.debeElegirEntidad() ? router.parseUrl('/elegir-entidad') : true;
};

/** Exige un permiso de la matriz (`MODULO:VER|EDITAR`). */
export function permisoGuard(permiso: string): CanActivateFn {
  return async () => {
    const sesion = inject(SesionService);
    const router = inject(Router);
    const navegador = inject(Navegador);
    const yo = await sesion.asegurarCargada();
    if (!yo) {
      navegador.irALogin();
      return false;
    }
    return sesion.tienePermiso(permiso) ? true : router.parseUrl('/sin-permiso');
  };
}

/** Exige el rol `superadmin` de Mananta (plataforma). */
export const superAdminGuard: CanActivateFn = async () => {
  const sesion = inject(SesionService);
  const router = inject(Router);
  const navegador = inject(Navegador);
  const yo = await sesion.asegurarCargada();
  if (!yo) {
    navegador.irALogin();
    return false;
  }
  return yo.superAdmin ? true : router.parseUrl('/sin-permiso');
};

/**
 * Exige que el módulo opcional esté activo en la entidad activa (S10) y que la persona pueda verlo en
 * la matriz de permisos (S12). Desactivado, la pantalla no existe: se muestra «no encontrado», como
 * hace la API con su `404`; activo pero sin permiso, «sin permiso».
 */
export function moduloGuard(modulo: ModuloOpcional): CanActivateFn {
  return async () => {
    const sesion = inject(SesionService);
    const router = inject(Router);
    await sesion.asegurarCargada();
    if (!sesion.moduloActivo(modulo)) return router.parseUrl('/no-encontrado');
    return sesion.tienePermiso(`${modulo}:VER`) ? true : router.parseUrl('/sin-permiso');
  };
}
