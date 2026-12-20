import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Espacio, Reserva } from '../gestion/reservas/reservas.service';

const API = '/api/reservas/portal';

/** Un tramo ocupado por una reserva aprobada, sin decir de quién. Sin horas, el día completo. */
export interface TramoOcupado {
  fecha: string;
  horaInicio: string | null;
  horaFin: string | null;
}

/** Lo que pide el hermano. El importe lo calcula el servidor. */
export interface DatosSolicitudReserva {
  espacioId: string;
  franjaId: string;
  fecha: string;
  horaInicio: string | null;
  horas: number | null;
  uso: string;
  personas: number | null;
  aceptaNormas: boolean;
}

/**
 * Reservas en el portal del hermano (S37). Va bajo `/api/reservas`: con el módulo apagado, todo da
 * 404. El hermano sale siempre de la sesión.
 */
@Injectable({ providedIn: 'root' })
export class ReservasPortalService {
  private readonly http = inject(HttpClient);

  espacios(): Promise<Espacio[]> {
    return firstValueFrom(this.http.get<Espacio[]>(`${API}/espacios`));
  }

  ocupacion(espacio: string, desde: string, hasta: string): Promise<TramoOcupado[]> {
    const params = new HttpParams().set('desde', desde).set('hasta', hasta);
    return firstValueFrom(
      this.http.get<TramoOcupado[]>(`${API}/espacios/${encodeURIComponent(espacio)}/ocupacion`, {
        params,
      }),
    );
  }

  mias(): Promise<Reserva[]> {
    return firstValueFrom(this.http.get<Reserva[]>(`${API}/mias`));
  }

  solicitar(datos: DatosSolicitudReserva): Promise<Reserva> {
    return firstValueFrom(this.http.post<Reserva>(API, datos));
  }

  cancelar(id: string): Promise<Reserva> {
    return firstValueFrom(this.http.post<Reserva>(`${API}/${encodeURIComponent(id)}/cancelar`, {}));
  }
}

/** Importe de lo que se pide: el coste de la franja, o por hora × horas. Nulo = gratis. */
export function importeEstimado(coste: number | null, horas: number | null): number | null {
  if (coste === null) return null;
  return horas === null ? coste : Math.round(coste * horas * 100) / 100;
}

/** Horas de inicio posibles («10:00», «10:15»…) en una ventana, para reservar `horas` enteras. */
export function horasDeInicio(inicio: string, fin: string, horas: number): string[] {
  const [hi, mi] = inicio.split(':').map(Number);
  const [hf, mf] = fin.split(':').map(Number);
  const desde = hi * 60 + mi;
  const hasta = hf * 60 + mf - horas * 60;
  const opciones: string[] = [];
  for (let m = desde; m <= hasta; m += 15) {
    opciones.push(
      `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`,
    );
  }
  return opciones;
}
