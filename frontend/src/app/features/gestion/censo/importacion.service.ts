import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';
import { FiltroEstado, OrdenCenso } from './censo.service';

export type ResultadoFila = 'NUEVA' | 'YA_EN_CENSO' | 'ERROR';

/** Error de una fila: sin el valor de la celda (puede ser un DNI o una cuenta). */
export interface ErrorImportacion {
  fila: number;
  columna: string | null;
  codigo: string;
}

export interface FilaImportacion {
  fila: number;
  numero: number | null;
  nombre: string | null;
  resultado: ResultadoFila;
}

export interface InformeImportacion {
  huella: string;
  filas: number;
  nuevas: number;
  omitidas: number;
  conErrores: number;
  errores: ErrorImportacion[];
  vistaPrevia: FilaImportacion[];
}

export interface ResultadoImportacion {
  creados: number;
  omitidos: number;
}

export interface FiltrosExportacion {
  buscar: string;
  estado: FiltroEstado;
  orden: OrdenCenso;
  categoria: string | null;
}

const IMPORTACION = '/api/censo/importacion';
const EXPORTACION = '/api/censo/exportacion';

/** Importación del censo desde Excel o CSV y exportación a Excel (S18). */
@Injectable({ providedIn: 'root' })
export class ImportacionService {
  private readonly http = inject(HttpClient);

  async descargarPlantilla(): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get(`${IMPORTACION}/plantilla`, { observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(
      respuesta.body ?? new Blob(),
      nombreDeDescarga(respuesta, 'plantilla-censo.xlsx'),
    );
  }

  /** Valida el fichero sin guardar nada. */
  validar(fichero: File): Promise<InformeImportacion> {
    return firstValueFrom(
      this.http.post<InformeImportacion>(`${IMPORTACION}/validacion`, formulario(fichero)),
    );
  }

  /** Importa el mismo fichero que se validó (lo comprueba el servidor con la huella). */
  importar(fichero: File, huella: string): Promise<ResultadoImportacion> {
    const datos = formulario(fichero);
    datos.append('huella', huella);
    return firstValueFrom(this.http.post<ResultadoImportacion>(IMPORTACION, datos));
  }

  /** Descarga el censo en Excel con los filtros de la lista. */
  async exportar(filtros: FiltrosExportacion): Promise<void> {
    let params = new HttpParams().set('estado', filtros.estado).set('orden', filtros.orden);
    if (filtros.buscar.trim()) params = params.set('buscar', filtros.buscar.trim());
    if (filtros.categoria) params = params.set('categoria', filtros.categoria);
    const respuesta = await firstValueFrom(
      this.http.get(EXPORTACION, { params, observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, 'censo.xlsx'));
  }
}

function formulario(fichero: File): FormData {
  const datos = new FormData();
  datos.append('fichero', fichero, fichero.name);
  return datos;
}

/** Informe que acompaña a un 422 `importacion_con_errores`, si viene. */
export function informeDeError(
  cuerpo: Record<string, unknown> | undefined,
): InformeImportacion | null {
  const informe = cuerpo?.['informe'];
  return typeof informe === 'object' && informe !== null ? (informe as InformeImportacion) : null;
}
