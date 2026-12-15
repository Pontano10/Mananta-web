import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

export type EstadoAnuncio = 'BORRADOR' | 'PUBLICADO' | 'RETIRADO';
export type DestinoAnuncio = 'TODOS' | 'SELECCION';
export type FiltroAnuncios = 'BORRADORES' | 'VIGENTES' | 'CADUCADOS' | 'RETIRADOS';
export const FILTROS_ANUNCIOS: readonly FiltroAnuncios[] = [
  'VIGENTES',
  'BORRADORES',
  'CADUCADOS',
  'RETIRADOS',
];

/** Fichero adjunto a un anuncio. */
export interface Adjunto {
  id: string;
  nombre: string;
  tipoMime: string;
  tamano: number;
}

/** Perfil o cargo que se puede elegir como destinatario. */
export interface PerfilDestinatario {
  id: string;
  codigo: string;
  nombre: string;
  tipo: 'BASE' | 'CARGO' | 'PERSONALIZADO';
}

/** Hermano que se puede elegir como destinatario: solo número y nombre. */
export interface HermanoDestinatario {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
}

export interface AnuncioResumen {
  id: string;
  titulo: string;
  estado: EstadoAnuncio;
  caducado: boolean;
  destino: DestinoAnuncio;
  caducaEl: string | null;
  publicadoEn: string | null;
  avisoEnviado: boolean;
  adjuntos: number;
  actualizado: string;
}

export interface PaginaAnuncios {
  elementos: AnuncioResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface AnuncioDetalle {
  id: string;
  titulo: string;
  cuerpoHtml: string;
  estado: EstadoAnuncio;
  caducado: boolean;
  destino: DestinoAnuncio;
  caducaEl: string | null;
  perfiles: PerfilDestinatario[];
  hermanos: HermanoDestinatario[];
  adjuntos: Adjunto[];
  publicadoEn: string | null;
  avisoEnviadoEn: string | null;
  creado: string;
  actualizado: string;
}

/** Lo que se guarda al redactar: el servidor sanea el HTML. */
export interface DatosAnuncio {
  titulo: string;
  cuerpoHtml: string;
  destino: DestinoAnuncio;
  caducaEl: string | null;
  perfiles: string[];
  hermanos: string[];
}

/** Personas que lo verán y correos que saldrían con el aviso. */
export interface Alcance {
  personas: number;
  correos: number;
}

const API = '/api/tablon';

function ruta(id: string): string {
  return `${API}/anuncios/${encodeURIComponent(id)}`;
}

/** Tablón de anuncios desde Gestión (S21). */
@Injectable({ providedIn: 'root' })
export class TablonService {
  private readonly http = inject(HttpClient);

  listar(filtro: FiltroAnuncios | null, pagina: number): Promise<PaginaAnuncios> {
    let params = new HttpParams().set('pagina', pagina);
    if (filtro) params = params.set('estado', filtro);
    return firstValueFrom(this.http.get<PaginaAnuncios>(`${API}/anuncios`, { params }));
  }

  detalle(id: string): Promise<AnuncioDetalle> {
    return firstValueFrom(this.http.get<AnuncioDetalle>(ruta(id)));
  }

  crear(datos: DatosAnuncio): Promise<AnuncioDetalle> {
    return firstValueFrom(this.http.post<AnuncioDetalle>(`${API}/anuncios`, datos));
  }

  guardar(id: string, datos: DatosAnuncio): Promise<AnuncioDetalle> {
    return firstValueFrom(this.http.put<AnuncioDetalle>(ruta(id), datos));
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(ruta(id)));
  }

  alcance(id: string): Promise<Alcance> {
    return firstValueFrom(this.http.get<Alcance>(`${ruta(id)}/alcance`));
  }

  publicar(id: string, avisar: boolean): Promise<AnuncioDetalle> {
    return firstValueFrom(this.http.post<AnuncioDetalle>(`${ruta(id)}/publicar`, { avisar }));
  }

  retirar(id: string): Promise<AnuncioDetalle> {
    return firstValueFrom(this.http.post<AnuncioDetalle>(`${ruta(id)}/retirar`, null));
  }

  adjuntar(id: string, fichero: File): Promise<AnuncioDetalle> {
    const formulario = new FormData();
    formulario.append('fichero', fichero, fichero.name);
    return firstValueFrom(this.http.post<AnuncioDetalle>(`${ruta(id)}/adjuntos`, formulario));
  }

  quitarAdjunto(id: string, ficheroId: string): Promise<AnuncioDetalle> {
    return firstValueFrom(
      this.http.delete<AnuncioDetalle>(`${ruta(id)}/adjuntos/${encodeURIComponent(ficheroId)}`),
    );
  }

  descargar(id: string, adjunto: Adjunto): Promise<void> {
    return descargarDe(
      this.http,
      `${ruta(id)}/adjuntos/${encodeURIComponent(adjunto.id)}`,
      adjunto,
    );
  }

  perfiles(): Promise<PerfilDestinatario[]> {
    return firstValueFrom(this.http.get<PerfilDestinatario[]>(`${API}/destinatarios/perfiles`));
  }

  buscarHermanos(texto: string): Promise<HermanoDestinatario[]> {
    const params = new HttpParams().set('buscar', texto);
    return firstValueFrom(
      this.http.get<HermanoDestinatario[]>(`${API}/destinatarios/hermanos`, { params }),
    );
  }
}

/** Descarga un adjunto con la sesión (cookie) y lo guarda con su nombre. */
export async function descargarDe(http: HttpClient, url: string, adjunto: Adjunto): Promise<void> {
  const respuesta = await firstValueFrom(
    http.get(url, { observe: 'response', responseType: 'blob' }),
  );
  guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, adjunto.nombre));
}

/** Tamaño legible: «820 KB», «2,4 MB». */
export function tamanoLegible(bytes: number): string {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toLocaleString('es-ES', { maximumFractionDigits: 1 })} MB`;
}

/** «N.º 12 · Nombre Apellido1 Apellido2». */
export function nombreHermano(h: HermanoDestinatario): string {
  return [h.nombre, h.apellido1, h.apellido2].filter((x) => !!x).join(' ');
}

/** Clave de traducción del estado que se muestra (un publicado caducado se ve como «Caducado»). */
export function claveEstado(a: { estado: EstadoAnuncio; caducado: boolean }): string {
  return a.caducado ? 'tablon.estados.CADUCADO' : `tablon.estados.${a.estado}`;
}
