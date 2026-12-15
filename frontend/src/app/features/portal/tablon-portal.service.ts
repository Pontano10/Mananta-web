import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Adjunto, descargarDe } from '../gestion/tablon/tablon.service';

/** Anuncio en la lista de mi portal: con un extracto sin formato. */
export interface AnuncioPortalResumen {
  id: string;
  titulo: string;
  extracto: string;
  publicadoEn: string;
  caducaEl: string | null;
  adjuntos: number;
}

export interface PaginaAnunciosPortal {
  elementos: AnuncioPortalResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface AnuncioPortal {
  id: string;
  titulo: string;
  cuerpoHtml: string;
  publicadoEn: string;
  caducaEl: string | null;
  adjuntos: Adjunto[];
}

const API = '/api/portal/tablon';

/** Tablón en mi portal (S21): el servidor decide qué anuncios me corresponden. */
@Injectable({ providedIn: 'root' })
export class TablonPortalService {
  private readonly http = inject(HttpClient);

  listar(pagina: number): Promise<PaginaAnunciosPortal> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(this.http.get<PaginaAnunciosPortal>(API, { params }));
  }

  detalle(id: string): Promise<AnuncioPortal> {
    return firstValueFrom(this.http.get<AnuncioPortal>(`${API}/${encodeURIComponent(id)}`));
  }

  descargar(id: string, adjunto: Adjunto): Promise<void> {
    return descargarDe(
      this.http,
      `${API}/${encodeURIComponent(id)}/adjuntos/${encodeURIComponent(adjunto.id)}`,
      adjunto,
    );
  }
}
