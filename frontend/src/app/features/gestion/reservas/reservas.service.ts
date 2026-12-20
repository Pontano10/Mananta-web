import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

const API = '/api/reservas/espacios';

/** Cómo se reserva una franja (S36). */
export type TipoFranja = 'DIA_COMPLETO' | 'MEDIO_DIA' | 'HORAS';
export const TIPOS_FRANJA: readonly TipoFranja[] = ['DIA_COMPLETO', 'MEDIO_DIA', 'HORAS'];
/** 1 = lunes … 7 = domingo. */
export const DIAS_SEMANA: readonly number[] = [1, 2, 3, 4, 5, 6, 7];

export interface Franja {
  id: string;
  nombre: string;
  tipo: TipoFranja;
  /** «09:00» o «09:00:00»; nula en día completo. */
  horaInicio: string | null;
  horaFin: string | null;
  duracionMinHoras: number | null;
  duracionMaxHoras: number | null;
  dias: number[];
  /** Sin coste = gratis; en `HORAS`, por hora. */
  coste: number | null;
  version: number;
}

export interface Espacio {
  id: string;
  nombre: string;
  descripcion: string | null;
  aforo: number | null;
  normas: string | null;
  antelacionMinDias: number;
  antelacionMaxDias: number;
  archivado: boolean;
  numFranjas: number;
  /** Solo en el detalle. */
  franjas: Franja[];
  version: number;
}

export interface DatosEspacio {
  nombre: string;
  descripcion: string | null;
  aforo: number | null;
  normas: string | null;
  antelacionMinDias: number | null;
  antelacionMaxDias: number | null;
  version?: number;
}

export interface DatosFranja {
  nombre: string;
  tipo: TipoFranja;
  horaInicio: string | null;
  horaFin: string | null;
  duracionMinHoras: number | null;
  duracionMaxHoras: number | null;
  dias: number[];
  coste: number | null;
  version?: number;
}

/** «09:00:00» → «09:00». */
export function hora(valor: string | null): string {
  return valor ? valor.slice(0, 5) : '';
}

/** API de espacios reservables y franjas (S36). Con el módulo Reservas apagado, todo da 404. */
@Injectable({ providedIn: 'root' })
export class ReservasService {
  private readonly http = inject(HttpClient);

  espacios(archivados: boolean): Promise<Espacio[]> {
    const params = new HttpParams().set('archivados', archivados);
    return firstValueFrom(this.http.get<Espacio[]>(API, { params }));
  }

  espacio(id: string): Promise<Espacio> {
    return firstValueFrom(this.http.get<Espacio>(`${API}/${encodeURIComponent(id)}`));
  }

  crear(datos: DatosEspacio): Promise<Espacio> {
    return firstValueFrom(this.http.post<Espacio>(API, datos));
  }

  modificar(id: string, datos: DatosEspacio): Promise<Espacio> {
    return firstValueFrom(this.http.put<Espacio>(`${API}/${encodeURIComponent(id)}`, datos));
  }

  archivar(id: string, archivar: boolean): Promise<Espacio> {
    const accion = archivar ? 'archivar' : 'recuperar';
    return firstValueFrom(
      this.http.post<Espacio>(`${API}/${encodeURIComponent(id)}/${accion}`, {}),
    );
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${API}/${encodeURIComponent(id)}`));
  }

  crearFranja(espacio: string, datos: DatosFranja): Promise<Franja> {
    return firstValueFrom(
      this.http.post<Franja>(`${API}/${encodeURIComponent(espacio)}/franjas`, datos),
    );
  }

  modificarFranja(espacio: string, id: string, datos: DatosFranja): Promise<Franja> {
    return firstValueFrom(
      this.http.put<Franja>(
        `${API}/${encodeURIComponent(espacio)}/franjas/${encodeURIComponent(id)}`,
        datos,
      ),
    );
  }

  borrarFranja(espacio: string, id: string): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(
        `${API}/${encodeURIComponent(espacio)}/franjas/${encodeURIComponent(id)}`,
      ),
    );
  }
}
