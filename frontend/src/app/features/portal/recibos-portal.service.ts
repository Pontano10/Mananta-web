import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../shared/descarga/descarga';
import { EstadoRecibo, MedioCobro, TipoRecibo } from '../gestion/tesoreria/tesoreria.service';

export type FormaPago = 'DOMICILIACION' | 'VENTANILLA';

/** Un recibo mío o que pago, visto desde el portal (S32). */
export interface ReciboPortal {
  id: string;
  ejercicio: number;
  numero: string;
  hermanoId: string;
  hermanoNombre: string | null;
  /** El recibo es de quien lo mira (no de un dependiente). */
  propio: boolean;
  pagadorNombre: string | null;
  concepto: string;
  tipo: TipoRecibo;
  fechaInicio: string;
  fechaFin: string | null;
  importe: number;
  importeCobrado: number;
  pendiente: number;
  formaPago: FormaPago;
  estado: EstadoRecibo;
  motivoDevolucion: string | null;
}

/** Un pago vigente de un recibo. */
export interface PagoPortal {
  fecha: string;
  importe: number;
  medio: MedioCobro;
}

export interface DetalleReciboPortal {
  recibo: ReciboPortal;
  pagos: PagoPortal[];
}

/** Lo que queda por pagar, de todos los ejercicios. */
export interface ResumenRecibosPortal {
  pendientes: number;
  importePendiente: number;
  /** De los pendientes, los que tienen la fecha de cargo por llegar (S50). */
  futuros: number;
  importeFuturo: number;
}

export interface PaginaRecibosPortal {
  elementos: ReciboPortal[];
  pagina: number;
  tamano: number;
  total: number;
  ejercicio: number;
  ejercicios: number[];
  resumen: ResumenRecibosPortal;
}

const API = '/api/portal/recibos';

/** Clave de traducción del estado de un recibo, en lenguaje llano para el hermano. */
export function claveEstadoPortal(r: Pick<ReciboPortal, 'estado' | 'formaPago'>): string {
  if (r.estado === 'PENDIENTE' && r.formaPago === 'DOMICILIACION') {
    return 'portal.recibos.estado.PENDIENTE_DOMICILIADO';
  }
  return 'portal.recibos.estado.' + r.estado;
}

/** «Mis recibos» del portal (S32): el servidor decide cuáles me corresponden. */
@Injectable({ providedIn: 'root' })
export class RecibosPortalService {
  private readonly http = inject(HttpClient);

  listar(
    ejercicio: number | null,
    soloPendientes: boolean,
    pagina: number,
  ): Promise<PaginaRecibosPortal> {
    let params = new HttpParams().set('pagina', pagina);
    if (ejercicio !== null) params = params.set('ejercicio', ejercicio);
    if (soloPendientes) params = params.set('soloPendientes', true);
    return firstValueFrom(this.http.get<PaginaRecibosPortal>(API, { params }));
  }

  resumen(): Promise<ResumenRecibosPortal> {
    return firstValueFrom(this.http.get<ResumenRecibosPortal>(`${API}/resumen`));
  }

  detalle(id: string): Promise<DetalleReciboPortal> {
    return firstValueFrom(this.http.get<DetalleReciboPortal>(`${API}/${encodeURIComponent(id)}`));
  }

  async pdf(id: string): Promise<void> {
    const r = await firstValueFrom(
      this.http.get(`${API}/${encodeURIComponent(id)}/pdf`, {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'recibo.pdf'));
  }
}
