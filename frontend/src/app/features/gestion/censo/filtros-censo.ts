import { HttpParams } from '@angular/common/http';
import { ParamMap, Params } from '@angular/router';
import type { FiltroEstado, OrdenCenso } from './censo.service';

/** Filtro por acceso a la aplicación (S19). */
export type FiltroAcceso = 'TODOS' | 'CON_ACCESO' | 'INVITACION_PENDIENTE' | 'SIN_ACCESO';

/**
 * Filtros del censo (S16–S19), comunes a la lista, al Excel, al listado PDF y a las etiquetas. Edad y
 * antigüedad en años cumplidos, ambos extremos incluidos; `null` = sin límite.
 */
export interface FiltrosCenso {
  buscar: string;
  estado: FiltroEstado;
  orden: OrdenCenso;
  categoria: string | null;
  antiguedadDesde: number | null;
  antiguedadHasta: number | null;
  edadDesde: number | null;
  edadHasta: number | null;
  acceso: FiltroAcceso;
}

export const ESTADOS: readonly FiltroEstado[] = ['ACTIVO', 'BAJA', 'TODOS'];
export const ORDENES: readonly OrdenCenso[] = ['NUMERO', 'NOMBRE', 'ANTIGUEDAD'];
export const ACCESOS: readonly FiltroAcceso[] = [
  'TODOS',
  'CON_ACCESO',
  'INVITACION_PENDIENTE',
  'SIN_ACCESO',
];
export const MAXIMO_ANIOS = 120;

/** Lo que muestra el censo al entrar: los activos por número. */
export const FILTROS_POR_DEFECTO: FiltrosCenso = {
  buscar: '',
  estado: 'ACTIVO',
  orden: 'NUMERO',
  categoria: null,
  antiguedadDesde: null,
  antiguedadHasta: null,
  edadDesde: null,
  edadHasta: null,
  acceso: 'TODOS',
};

const RANGOS = ['antiguedadDesde', 'antiguedadHasta', 'edadDesde', 'edadHasta'] as const;

/** Filtros avanzados que tienen valor, para mostrarlos como resumen y poder quitarlos uno a uno. */
export type FiltroAvanzado = 'antiguedad' | 'edad' | 'acceso';

function anios(valor: string | null): number | null {
  if (valor === null || !/^\d{1,3}$/.test(valor)) return null;
  const n = Number(valor);
  return n <= MAXIMO_ANIOS ? n : null;
}

function de<T extends string>(valor: string | null, validos: readonly T[], porDefecto: T): T {
  return validos.includes(valor as T) ? (valor as T) : porDefecto;
}

/** Filtros de la URL; lo que no se entiende se ignora y toma el valor por defecto. */
export function filtrosDeUrl(params: ParamMap): FiltrosCenso {
  const filtros: FiltrosCenso = {
    buscar: (params.get('buscar') ?? '').slice(0, 100),
    estado: de(params.get('estado'), ESTADOS, FILTROS_POR_DEFECTO.estado),
    orden: de(params.get('orden'), ORDENES, FILTROS_POR_DEFECTO.orden),
    categoria: params.get('categoria') || null,
    antiguedadDesde: anios(params.get('antiguedadDesde')),
    antiguedadHasta: anios(params.get('antiguedadHasta')),
    edadDesde: anios(params.get('edadDesde')),
    edadHasta: anios(params.get('edadHasta')),
    acceso: de(params.get('acceso'), ACCESOS, FILTROS_POR_DEFECTO.acceso),
  };
  return filtros;
}

/** Parámetros de la URL: solo los que difieren del valor por defecto, para que quede corta. */
export function filtrosAUrl(filtros: FiltrosCenso): Params {
  const params: Params = {};
  const buscar = filtros.buscar.trim();
  if (buscar) params['buscar'] = buscar;
  if (filtros.estado !== FILTROS_POR_DEFECTO.estado) params['estado'] = filtros.estado;
  if (filtros.orden !== FILTROS_POR_DEFECTO.orden) params['orden'] = filtros.orden;
  if (filtros.categoria) params['categoria'] = filtros.categoria;
  for (const r of RANGOS) {
    if (filtros[r] !== null) params[r] = String(filtros[r]);
  }
  if (filtros.acceso !== 'TODOS') params['acceso'] = filtros.acceso;
  return params;
}

/** Parámetros de la API: todos los que tienen valor. */
export function filtrosAApi(filtros: FiltrosCenso, base = new HttpParams()): HttpParams {
  let params = base.set('estado', filtros.estado).set('orden', filtros.orden);
  const buscar = filtros.buscar.trim();
  if (buscar) params = params.set('buscar', buscar);
  if (filtros.categoria) params = params.set('categoria', filtros.categoria);
  for (const r of RANGOS) {
    const valor = filtros[r];
    if (valor !== null) params = params.set(r, valor);
  }
  if (filtros.acceso !== 'TODOS') params = params.set('acceso', filtros.acceso);
  return params;
}

/** Filtros avanzados en uso. */
export function avanzadosActivos(filtros: FiltrosCenso): FiltroAvanzado[] {
  const activos: FiltroAvanzado[] = [];
  if (filtros.antiguedadDesde !== null || filtros.antiguedadHasta !== null)
    activos.push('antiguedad');
  if (filtros.edadDesde !== null || filtros.edadHasta !== null) activos.push('edad');
  if (filtros.acceso !== 'TODOS') activos.push('acceso');
  return activos;
}

/** Los mismos filtros sin uno de los avanzados. */
export function sinFiltro(filtros: FiltrosCenso, filtro: FiltroAvanzado): FiltrosCenso {
  switch (filtro) {
    case 'antiguedad':
      return { ...filtros, antiguedadDesde: null, antiguedadHasta: null };
    case 'edad':
      return { ...filtros, edadDesde: null, edadHasta: null };
    case 'acceso':
      return { ...filtros, acceso: 'TODOS' };
  }
}

/** Clave de traducción y parámetros del resumen de un rango («de 65 a 80 años», «65 años o más»…). */
export function textoRango(
  desde: number | null,
  hasta: number | null,
): {
  clave: string;
  params: Record<string, number>;
} {
  if (desde !== null && hasta !== null) {
    return desde === hasta
      ? { clave: 'censo.avanzado.rango.exacto', params: { anios: desde } }
      : { clave: 'censo.avanzado.rango.entre', params: { desde, hasta } };
  }
  if (desde !== null) return { clave: 'censo.avanzado.rango.desde', params: { desde } };
  return { clave: 'censo.avanzado.rango.hasta', params: { hasta: hasta ?? 0 } };
}

/** ¿Algún rango con «desde» mayor que «hasta»? Devuelve el primero que falla. */
export function rangoIncoherente(filtros: FiltrosCenso): 'antiguedad' | 'edad' | null {
  const mal = (d: number | null, h: number | null) => d !== null && h !== null && d > h;
  if (mal(filtros.antiguedadDesde, filtros.antiguedadHasta)) return 'antiguedad';
  if (mal(filtros.edadDesde, filtros.edadHasta)) return 'edad';
  return null;
}
