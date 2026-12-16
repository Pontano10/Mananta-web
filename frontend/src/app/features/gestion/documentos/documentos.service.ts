import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { HermanoDestinatario, PerfilDestinatario, descargarDe } from '../tablon/tablon.service';

export type VisibilidadDocumento = 'INTERNO' | 'SOLO_CARGOS' | 'TODOS' | 'SELECCION';
export const VISIBILIDADES: readonly VisibilidadDocumento[] = [
  'INTERNO',
  'SOLO_CARGOS',
  'TODOS',
  'SELECCION',
];

export interface Carpeta {
  id: string;
  nombre: string;
  padreId: string | null;
  nivel: number;
  documentos: number;
}

export interface DocumentoResumen {
  id: string;
  titulo: string;
  carpetaId: string | null;
  visibilidad: VisibilidadDocumento;
  versionVigente: number;
  nombre: string | null;
  tipoMime: string | null;
  tamano: number;
  actualizado: string;
}

export interface PaginaDocumentos {
  elementos: DocumentoResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface VersionDocumento {
  id: string;
  numero: number;
  nombre: string;
  tipoMime: string;
  tamano: number;
  nota: string | null;
  subidoPor: string;
  subido: string;
  vigente: boolean;
}

export interface DocumentoDetalle {
  id: string;
  titulo: string;
  descripcion: string | null;
  carpetaId: string | null;
  ruta: Carpeta[];
  visibilidad: VisibilidadDocumento;
  perfiles: PerfilDestinatario[];
  hermanos: HermanoDestinatario[];
  versiones: VersionDocumento[];
  publicadoEn: string | null;
  creado: string;
  actualizado: string;
}

export interface DatosDocumento {
  titulo: string;
  descripcion: string | null;
  carpetaId: string | null;
  visibilidad: VisibilidadDocumento;
  perfiles: string[];
  hermanos: string[];
}

const API = '/api/documentos';

function ruta(id: string): string {
  return `${API}/${encodeURIComponent(id)}`;
}

/** Biblioteca de documentos desde Gestión (S23). */
@Injectable({ providedIn: 'root' })
export class DocumentosService {
  private readonly http = inject(HttpClient);

  carpetas(): Promise<Carpeta[]> {
    return firstValueFrom(this.http.get<Carpeta[]>(`${API}/carpetas`));
  }

  crearCarpeta(nombre: string, padreId: string | null): Promise<Carpeta> {
    return firstValueFrom(this.http.post<Carpeta>(`${API}/carpetas`, { nombre, padreId }));
  }

  cambiarCarpeta(id: string, nombre: string, padreId: string | null): Promise<Carpeta> {
    return firstValueFrom(
      this.http.put<Carpeta>(`${API}/carpetas/${encodeURIComponent(id)}`, { nombre, padreId }),
    );
  }

  borrarCarpeta(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${API}/carpetas/${encodeURIComponent(id)}`));
  }

  listar(carpeta: string | null, buscar: string, pagina: number): Promise<PaginaDocumentos> {
    let params = new HttpParams().set('pagina', pagina);
    if (buscar) params = params.set('buscar', buscar);
    else if (carpeta) params = params.set('carpeta', carpeta);
    return firstValueFrom(this.http.get<PaginaDocumentos>(API, { params }));
  }

  detalle(id: string): Promise<DocumentoDetalle> {
    return firstValueFrom(this.http.get<DocumentoDetalle>(ruta(id)));
  }

  crear(datos: DatosDocumento, fichero: File, nota: string): Promise<DocumentoDetalle> {
    const formulario = new FormData();
    formulario.append('datos', new Blob([JSON.stringify(datos)], { type: 'application/json' }));
    formulario.append('fichero', fichero, fichero.name);
    let params = new HttpParams();
    if (nota) params = params.set('nota', nota);
    return firstValueFrom(this.http.post<DocumentoDetalle>(API, formulario, { params }));
  }

  guardar(id: string, datos: DatosDocumento): Promise<DocumentoDetalle> {
    return firstValueFrom(this.http.put<DocumentoDetalle>(ruta(id), datos));
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(ruta(id)));
  }

  /** Personas que lo verían en el portal con esa visibilidad y selección. */
  alcance(
    visibilidad: VisibilidadDocumento,
    perfiles: string[],
    hermanos: string[],
  ): Promise<{ personas: number }> {
    return firstValueFrom(
      this.http.post<{ personas: number }>(`${API}/alcance`, { visibilidad, perfiles, hermanos }),
    );
  }

  subirVersion(id: string, fichero: File, nota: string): Promise<DocumentoDetalle> {
    const formulario = new FormData();
    formulario.append('fichero', fichero, fichero.name);
    let params = new HttpParams();
    if (nota) params = params.set('nota', nota);
    return firstValueFrom(
      this.http.post<DocumentoDetalle>(`${ruta(id)}/versiones`, formulario, { params }),
    );
  }

  borrarVersion(id: string, version: string): Promise<DocumentoDetalle> {
    return firstValueFrom(
      this.http.delete<DocumentoDetalle>(`${ruta(id)}/versiones/${encodeURIComponent(version)}`),
    );
  }

  descargar(id: string, version: VersionDocumento): Promise<void> {
    return descargarDe(
      this.http,
      `${ruta(id)}/versiones/${encodeURIComponent(version.id)}/descarga`,
      version,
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

/** Carpetas de la raíz a la indicada (incluida), a partir de la lista plana. */
export function rutaDe<T extends { id: string; padreId: string | null }>(
  carpetas: readonly T[],
  id: string | null,
): T[] {
  const porId = new Map(carpetas.map((c) => [c.id, c]));
  const ruta: T[] = [];
  const vistas = new Set<string>();
  let actual = id ? porId.get(id) : undefined;
  while (actual && !vistas.has(actual.id)) {
    vistas.add(actual.id);
    ruta.unshift(actual);
    actual = actual.padreId ? porId.get(actual.padreId) : undefined;
  }
  return ruta;
}

/** Subcarpetas directas de `padre` (null = raíz), por nombre. */
export function hijasDe<T extends { nombre: string; padreId: string | null }>(
  carpetas: readonly T[],
  padre: string | null,
): T[] {
  return carpetas
    .filter((c) => c.padreId === padre)
    .sort((a, b) => a.nombre.localeCompare(b.nombre, 'es'));
}

/** Nombre con su ruta («Actas / 2026»), para elegir carpeta en una lista. */
export function nombreConRuta(carpetas: readonly Carpeta[], id: string): string {
  return rutaDe(carpetas, id)
    .map((c) => c.nombre)
    .join(' / ');
}

/** Tipo de fichero legible a partir del MIME: «PDF», «Word», «Excel», «Imagen». */
export function claveTipo(tipoMime: string | null): string {
  if (!tipoMime) return 'documentos.tipos.otro';
  if (tipoMime === 'application/pdf') return 'documentos.tipos.pdf';
  if (tipoMime.includes('wordprocessingml')) return 'documentos.tipos.word';
  if (tipoMime.includes('spreadsheetml')) return 'documentos.tipos.excel';
  if (tipoMime.startsWith('image/')) return 'documentos.tipos.imagen';
  return 'documentos.tipos.otro';
}
