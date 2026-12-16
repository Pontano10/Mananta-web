import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';
import { ResultadoQuorum } from './convocatorias.service';

export type EstadoActa = 'BORRADOR' | 'APROBADA';
export const ESTADOS_ACTA: readonly EstadoActa[] = ['BORRADOR', 'APROBADA'];

export interface ActaResumen {
  id: string;
  convocatoriaId: string;
  titulo: string;
  tipoActo: string | null;
  fechaReunion: string | null;
  estado: EstadoActa;
  anio: number;
  numero: number | null;
  fechaAprobacion: string | null;
}

export interface PaginaActas {
  elementos: ActaResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface PendienteActa {
  convocatoriaId: string;
  titulo: string;
  tipoActo: string | null;
  fecha: string;
}

/** Datos de la reunión: al momento en un borrador, congelados al aprobar. */
export interface DatosReunion {
  entidad: string;
  cif: string | null;
  tipoEntidad: 'CORPORACION' | 'COFRADIA';
  tipoActo: string | null;
  convocatoria: string;
  fecha: string;
  horaPrimera: string;
  horaSegunda: string | null;
  lugar: string | null;
  puntos: string[];
  convocados: number;
  presentes: number;
  excusados: number;
  quorum: ResultadoQuorum | null;
  asistentes: string[];
  excusadosNombres: string[];
}

export interface Diligencia {
  id: string;
  texto: string;
  creado: string;
}

export interface ActaDetalle {
  id: string;
  convocatoriaId: string;
  titulo: string;
  cuerpo: string;
  incluirAsistentes: boolean;
  estado: EstadoActa;
  anio: number;
  numero: number | null;
  fechaAprobacion: string | null;
  aprobadaEn: string | null;
  aprobadaMomento: string | null;
  pdfHuella: string | null;
  reunion: DatosReunion;
  diligencias: Diligencia[];
  version: number;
  creado: string;
  actualizado: string;
}

export interface DatosActa {
  titulo: string;
  cuerpo: string;
  incluirAsistentes: boolean;
  version: number;
}

const API = '/api/secretaria';

function ruta(id: string): string {
  return `${API}/actas/${encodeURIComponent(id)}`;
}

/** Actas y libro de actas (S25). */
@Injectable({ providedIn: 'root' })
export class ActasService {
  private readonly http = inject(HttpClient);

  listar(anio: number | null, estado: EstadoActa | null, pagina: number): Promise<PaginaActas> {
    let params = new HttpParams().set('pagina', pagina);
    if (anio) params = params.set('anio', anio);
    if (estado) params = params.set('estado', estado);
    return firstValueFrom(this.http.get<PaginaActas>(`${API}/actas`, { params }));
  }

  pendientes(): Promise<PendienteActa[]> {
    return firstValueFrom(this.http.get<PendienteActa[]>(`${API}/actas/pendientes`));
  }

  detalle(id: string): Promise<ActaDetalle> {
    return firstValueFrom(this.http.get<ActaDetalle>(ruta(id)));
  }

  crear(convocatoriaId: string): Promise<ActaDetalle> {
    return firstValueFrom(
      this.http.post<ActaDetalle>(
        `${API}/convocatorias/${encodeURIComponent(convocatoriaId)}/acta`,
        null,
      ),
    );
  }

  guardar(id: string, datos: DatosActa): Promise<ActaDetalle> {
    return firstValueFrom(this.http.put<ActaDetalle>(ruta(id), datos));
  }

  aprobar(id: string, fecha: string, aprobadaEn: string | null): Promise<ActaDetalle> {
    return firstValueFrom(
      this.http.post<ActaDetalle>(`${ruta(id)}/aprobar`, { fecha, aprobadaEn }),
    );
  }

  anadirDiligencia(id: string, texto: string): Promise<ActaDetalle> {
    return firstValueFrom(this.http.post<ActaDetalle>(`${ruta(id)}/diligencias`, { texto }));
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(ruta(id)));
  }

  /** Descarga el PDF del acta (definitivo o borrador) y lo guarda. */
  async descargarPdf(id: string): Promise<void> {
    await this.descargar(`${ruta(id)}/pdf`, 'acta.pdf');
  }

  /** Descarga el libro de actas del año y lo guarda. */
  async descargarLibro(anio: number): Promise<void> {
    await this.descargar(`${API}/actas/libro?anio=${anio}`, `libro-de-actas-${anio}.pdf`);
  }

  private async descargar(url: string, porDefecto: string): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get(url, { observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, porDefecto));
  }
}

/** «Acta 3/2026» o nada si aún no tiene número. */
export function numeroActa(a: { numero: number | null; anio: number }): string {
  return a.numero ? `${a.numero}/${a.anio}` : '';
}

/** Fecha de hoy en Madrid como `aaaa-mm-dd`. */
export function hoyEnMadrid(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
}
