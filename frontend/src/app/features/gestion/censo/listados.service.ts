import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';
import { FiltrosCenso, filtrosAApi } from './filtros-censo';

/** Columnas del listado PDF (S19), en el orden en que se ofrecen. */
export const COLUMNAS_LISTADO = [
  'NUMERO',
  'NOMBRE',
  'DNI',
  'FECHA_NACIMIENTO',
  'EDAD',
  'FECHA_ALTA',
  'ANTIGUEDAD',
  'ESTADO',
  'CATEGORIA',
  'TELEFONO',
  'EMAIL',
  'DIRECCION',
  'PAGADOR',
  'ACCESO',
] as const;
export type ColumnaListado = (typeof COLUMNAS_LISTADO)[number];
export const COLUMNAS_POR_DEFECTO: readonly ColumnaListado[] = [
  'NUMERO',
  'NOMBRE',
  'FECHA_ALTA',
  'ANTIGUEDAD',
];
export const MAXIMO_COLUMNAS = 8;
export const APAISADO_DESDE = 6;
export const ETIQUETAS_POR_HOJA = 24;
export const MAXIMO_TITULO = 100;

/** Cuántos salen con un filtro. Si pasan del máximo, sin detalles. */
export interface RecuentoCenso {
  total: number;
  sinDireccion: number | null;
  etiquetas: number | null;
  maximo: number;
}

/** Listado PDF y etiquetas del censo con los filtros de la lista (S19). */
@Injectable({ providedIn: 'root' })
export class ListadosService {
  private readonly http = inject(HttpClient);

  recuento(filtros: FiltrosCenso, porFamilia = false): Promise<RecuentoCenso> {
    let params = filtrosAApi(filtros);
    if (porFamilia) params = params.set('porFamilia', true);
    return firstValueFrom(this.http.get<RecuentoCenso>('/api/censo/recuento', { params }));
  }

  listado(
    filtros: FiltrosCenso,
    columnas: readonly ColumnaListado[],
    titulo: string,
  ): Promise<void> {
    let params = filtrosAApi(filtros).set('columnas', columnas.join(','));
    if (titulo.trim()) params = params.set('titulo', titulo.trim());
    return this.descargar('/api/censo/listado', params, 'listado.pdf');
  }

  etiquetas(filtros: FiltrosCenso, inicio: number, porFamilia: boolean): Promise<void> {
    let params = filtrosAApi(filtros).set('inicio', inicio);
    if (porFamilia) params = params.set('porFamilia', true);
    return this.descargar('/api/censo/etiquetas', params, 'etiquetas.pdf');
  }

  private async descargar(url: string, params: HttpParams, porDefecto: string): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get(url, { params, observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, porDefecto));
  }
}
