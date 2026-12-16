import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Evento, Rango } from '../../shared/calendario/calendario';

const API = '/api/portal/calendario';

/** Calendario en mi portal (S22): el servidor decide qué eventos me corresponden. */
@Injectable({ providedIn: 'root' })
export class CalendarioPortalService {
  private readonly http = inject(HttpClient);

  listar(rango: Rango): Promise<Evento[]> {
    const params = new HttpParams().set('desde', rango.desde).set('hasta', rango.hasta);
    return firstValueFrom(this.http.get<Evento[]>(API, { params }));
  }

  detalle(id: string): Promise<Evento> {
    return firstValueFrom(this.http.get<Evento>(`${API}/${encodeURIComponent(id)}`));
  }

  proximos(): Promise<Evento[]> {
    return firstValueFrom(this.http.get<Evento[]>(`${API}/proximos`));
  }
}
