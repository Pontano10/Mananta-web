/**
 * Respuesta de `GET /api/yo` (la implementa el backend en S04 y la amplían S05, S10 y S11).
 * Nunca contiene tokens: la sesión es una cookie HttpOnly del BFF.
 */
export interface Yo {
  usuario: { id: string; nombre: string; correo: string };
  superAdmin: boolean;
  entidadActiva: EntidadResumen | null;
  /** Permisos efectivos en la entidad activa, como `MODULO:VER` o `MODULO:EDITAR`. */
  permisos: string[];
}

export interface EntidadResumen {
  id: string;
  nombre: string;
  tipo: 'CORPORACION' | 'COFRADIA';
  logoUrl?: string | null;
}

/** Niveles de la matriz de permisos (ESPECIFICACION §3): EDITAR incluye VER. */
export type NivelPermiso = 'VER' | 'EDITAR';

/** `TESORERIA:VER` → el permiso se cumple con `TESORERIA:VER` o con `TESORERIA:EDITAR`. */
export function cumplePermiso(permisos: readonly string[], requerido: string): boolean {
  const [modulo, nivel] = requerido.split(':');
  if (!modulo || (nivel !== 'VER' && nivel !== 'EDITAR')) return false;
  if (permisos.includes(`${modulo}:EDITAR`)) return true;
  return nivel === 'VER' && permisos.includes(`${modulo}:VER`);
}
