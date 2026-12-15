import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { EstadoSolicitud } from '../../portal/portal.service';

export type { EstadoSolicitud } from '../../portal/portal.service';
export const ESTADOS_SOLICITUD: readonly EstadoSolicitud[] = [
  'PENDIENTE',
  'APLICADA',
  'RECHAZADA',
  'ANULADA',
];

/** Hermano citado en una solicitud. */
export interface HermanoSolicitud {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  estado: 'ACTIVO' | 'BAJA';
}

export interface SolicitudResumen {
  id: string;
  hermano: HermanoSolicitud | null;
  estado: EstadoSolicitud;
  campos: string[];
  conComentario: boolean;
  creadaEn: string;
  resueltaEn: string | null;
}

export interface PaginaSolicitudes {
  elementos: SolicitudResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

/** Un campo propuesto: `actual` solo mientras está pendiente; `propuesto` null = quitar el dato. */
export interface CambioSolicitud {
  campo: string;
  actual: string | null;
  propuesto: string | null;
}

export interface SolicitudDetalle {
  id: string;
  hermano: HermanoSolicitud | null;
  estado: EstadoSolicitud;
  cambios: CambioSolicitud[];
  comentario: string | null;
  creadaEn: string;
  resueltaEn: string | null;
  motivoRechazo: string | null;
}

/** Solicitudes de cambio de datos de los hermanos (S20), vistas desde Gestión. */
@Injectable({ providedIn: 'root' })
export class SolicitudesService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/censo/solicitudes';

  listar(estado: EstadoSolicitud | null, pagina: number): Promise<PaginaSolicitudes> {
    let params = new HttpParams().set('pagina', pagina);
    if (estado) params = params.set('estado', estado);
    return firstValueFrom(this.http.get<PaginaSolicitudes>(this.base, { params }));
  }

  async pendientes(): Promise<number> {
    const r = await firstValueFrom(
      this.http.get<{ pendientes: number }>(`${this.base}/pendientes`),
    );
    return r.pendientes;
  }

  detalle(id: string): Promise<SolicitudDetalle> {
    return firstValueFrom(
      this.http.get<SolicitudDetalle>(`${this.base}/${encodeURIComponent(id)}`),
    );
  }

  aplicar(id: string): Promise<SolicitudDetalle> {
    return firstValueFrom(
      this.http.post<SolicitudDetalle>(`${this.base}/${encodeURIComponent(id)}/aplicar`, null),
    );
  }

  rechazar(id: string, motivo: string): Promise<SolicitudDetalle> {
    return firstValueFrom(
      this.http.post<SolicitudDetalle>(`${this.base}/${encodeURIComponent(id)}/rechazar`, {
        motivo,
      }),
    );
  }
}
