/**
 * Respuesta de `GET /api/yo` y de `PUT /api/yo/entidad-activa` (S04, S05; la amplían S10 y S11).
 * Nunca contiene tokens: la sesión es una cookie HttpOnly del BFF.
 */
export interface Yo {
  usuario: { id: string; nombre: string; correo: string };
  superAdmin: boolean;
  entidadActiva: EntidadResumen | null;
  /** Entidades en las que la persona puede entrar (membresía activa y entidad no suspendida). */
  entidades: EntidadResumen[];
  /** Permisos efectivos en la entidad activa, como `MODULO:VER` o `MODULO:EDITAR`. */
  permisos: string[];
  /** Módulos opcionales activos en la entidad activa (S10). */
  modulos: ModuloOpcional[];
}

/** Módulos que cada entidad decide si usa (S10); el resto están siempre activos. */
export type ModuloOpcional = 'RESERVAS' | 'DONATIVOS' | 'FACTURACION';
export const MODULOS_OPCIONALES: readonly ModuloOpcional[] = [
  'RESERVAS',
  'DONATIVOS',
  'FACTURACION',
];

/** Tipos de entidad: cambian la terminología, los cargos y los actos iniciales (S11). */
export type TipoEntidad = 'CORPORACION' | 'COFRADIA';

export interface EntidadResumen {
  id: string;
  nombre: string;
  tipo: TipoEntidad;
  /** Solo en la entidad activa (S10): colores de marca y ruta del logotipo. */
  colorPrimario?: string | null;
  colorSecundario?: string | null;
  logoUrl?: string | null;
  /** Solo en la entidad activa (S11): nombre propio de la sede, si la entidad le ha puesto uno. */
  nombreSede?: string | null;
  /** Solo en la entidad activa (E9): para avisar en todas las pantallas si está en solo lectura. */
  estado?: 'PRUEBA' | 'ACTIVA' | 'SOLO_LECTURA' | 'SUSPENDIDA' | null;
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
