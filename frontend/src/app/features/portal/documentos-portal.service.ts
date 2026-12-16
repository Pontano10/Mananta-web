import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { descargarDe } from '../gestion/tablon/tablon.service';

/** Carpeta con algún documento para mí. */
export interface CarpetaPortal {
  id: string;
  nombre: string;
  padreId: string | null;
}

/** Documento de mi portal: solo la versión vigente. */
export interface DocumentoPortal {
  id: string;
  titulo: string;
  descripcion: string | null;
  carpetaId: string | null;
  nombre: string;
  tipoMime: string;
  tamano: number;
  version: number;
  actualizado: string | null;
}

export interface PaginaDocumentosPortal {
  elementos: DocumentoPortal[];
  pagina: number;
  tamano: number;
  total: number;
}

const API = '/api/portal/documentos';

/** Documentos en mi portal (S23): el servidor decide cuáles me corresponden. */
@Injectable({ providedIn: 'root' })
export class DocumentosPortalService {
  private readonly http = inject(HttpClient);

  carpetas(): Promise<CarpetaPortal[]> {
    return firstValueFrom(this.http.get<CarpetaPortal[]>(`${API}/carpetas`));
  }

  listar(carpeta: string | null, buscar: string, pagina: number): Promise<PaginaDocumentosPortal> {
    let params = new HttpParams().set('pagina', pagina);
    if (buscar) params = params.set('buscar', buscar);
    else if (carpeta) params = params.set('carpeta', carpeta);
    return firstValueFrom(this.http.get<PaginaDocumentosPortal>(API, { params }));
  }

  recientes(): Promise<DocumentoPortal[]> {
    return firstValueFrom(this.http.get<DocumentoPortal[]>(`${API}/recientes`));
  }

  descargar(documento: DocumentoPortal): Promise<void> {
    return descargarDe(this.http, `${API}/${encodeURIComponent(documento.id)}/descarga`, {
      id: documento.id,
      nombre: documento.nombre,
      tipoMime: documento.tipoMime,
      tamano: documento.tamano,
    });
  }
}
