import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

const API = '/api/reservas/espacios';
const SOLICITUDES = '/api/reservas/solicitudes';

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

/** Situación de una reserva (S37). */
export type EstadoReserva = 'PENDIENTE' | 'APROBADA' | 'RECHAZADA' | 'CANCELADA';
export const ESTADOS_RESERVA: readonly EstadoReserva[] = [
  'PENDIENTE',
  'APROBADA',
  'RECHAZADA',
  'CANCELADA',
];

/** Una reserva (S37). Fecha y horas de Madrid; sin horas, el día completo. Importe nulo = gratis. */
export interface Reserva {
  id: string;
  espacioId: string;
  espacioNombre: string;
  franjaNombre: string;
  tipoFranja: TipoFranja;
  fecha: string;
  horaInicio: string | null;
  horaFin: string | null;
  importe: number | null;
  uso: string;
  personas: number | null;
  estado: EstadoReserva;
  motivo: string | null;
  sinCoste: boolean;
  /** Solo en la gestión. */
  hermanoId: string | null;
  hermanoNumero: number | null;
  hermanoNombre: string | null;
  creado: string;
  resuelta: string | null;
  reciboId: string | null;
  /** Pendiente que choca con una aprobada: no se podrá aprobar. */
  chocaConAprobada: boolean;
  /** Cancelada con el recibo cobrado o en remesa: Tesorería tiene que revisarlo (E8). */
  reciboPorRevisar: boolean;
  version: number;
}

export interface PaginaReservas {
  elementos: Reserva[];
  total: number;
  pagina: number;
  tamano: number;
}

export interface ResultadoCancelacion {
  reserva: Reserva;
  /** El recibo tenía cobros o estaba en una remesa: no se ha anulado. */
  reciboPorRevisar: boolean;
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

  // --- Solicitudes (S37) ---------------------------------------------------------------------

  solicitudes(
    estado: EstadoReserva | null,
    pagina: number,
    reciboPorRevisar = false,
  ): Promise<PaginaReservas> {
    let params = new HttpParams().set('pagina', pagina);
    if (estado) params = params.set('estado', estado);
    if (reciboPorRevisar) params = params.set('reciboPorRevisar', true);
    return firstValueFrom(this.http.get<PaginaReservas>(SOLICITUDES, { params }));
  }

  async pendientes(): Promise<number> {
    const r = await firstValueFrom(
      this.http.get<{ pendientes: number }>(`${SOLICITUDES}/pendientes`),
    );
    return r.pendientes;
  }

  marcarReciboRevisado(id: string): Promise<Reserva> {
    return firstValueFrom(
      this.http.post<Reserva>(`${SOLICITUDES}/${encodeURIComponent(id)}/recibo-revisado`, {}),
    );
  }

  aprobar(id: string, version: number, sinCoste: boolean): Promise<Reserva> {
    return firstValueFrom(
      this.http.post<Reserva>(`${SOLICITUDES}/${encodeURIComponent(id)}/aprobar`, {
        version,
        sinCoste,
      }),
    );
  }

  rechazar(id: string, version: number, motivo: string): Promise<Reserva> {
    return firstValueFrom(
      this.http.post<Reserva>(`${SOLICITUDES}/${encodeURIComponent(id)}/rechazar`, {
        version,
        motivo,
      }),
    );
  }

  cancelar(id: string, version: number, motivo: string): Promise<ResultadoCancelacion> {
    return firstValueFrom(
      this.http.post<ResultadoCancelacion>(`${SOLICITUDES}/${encodeURIComponent(id)}/cancelar`, {
        version,
        motivo,
      }),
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

/** «sáb 14/03/2026» a partir de «2026-03-14». */
export function fechaReserva(iso: string, diasCortos: (dia: number) => string): string {
  const [anio, mes, dia] = iso.split('-').map(Number);
  const fecha = new Date(Date.UTC(anio, mes - 1, dia));
  const diaSemana = ((fecha.getUTCDay() + 6) % 7) + 1;
  return `${diasCortos(diaSemana)} ${String(dia).padStart(2, '0')}/${String(mes).padStart(2, '0')}/${anio}`;
}

/** Día de la semana (1 = lunes … 7 = domingo) de una fecha «aaaa-mm-dd». */
export function diaSemana(iso: string): number {
  const [anio, mes, dia] = iso.split('-').map(Number);
  return ((new Date(Date.UTC(anio, mes - 1, dia)).getUTCDay() + 6) % 7) + 1;
}

/** Minutos desde la medianoche de «09:30» o «09:30:00». */
export function minutos(valor: string): number {
  const [h, m] = valor.split(':').map(Number);
  return h * 60 + m;
}

/** Un tramo de un día en minutos [inicio, fin). Sin horas, el día entero. */
export function tramo(inicio: string | null, fin: string | null): [number, number] {
  return inicio && fin ? [minutos(inicio), minutos(fin)] : [0, 24 * 60];
}

/** Si dos tramos del mismo día se solapan (los contiguos no). */
export function seSolapan(a: [number, number], b: [number, number]): boolean {
  return a[0] < b[1] && b[0] < a[1];
}
