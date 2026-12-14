import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type TipoEntidad = 'CORPORACION' | 'COFRADIA';
export type EstadoEntidad = 'PRUEBA' | 'ACTIVA' | 'SOLO_LECTURA' | 'SUSPENDIDA';

export const TIPOS_ENTIDAD: readonly TipoEntidad[] = ['CORPORACION', 'COFRADIA'];
export const ESTADOS_ENTIDAD: readonly EstadoEntidad[] = [
  'PRUEBA',
  'ACTIVA',
  'SOLO_LECTURA',
  'SUSPENDIDA',
];

/** Datos editables de una entidad (los opcionales vacíos van como `null`). */
export interface DatosEntidad {
  nombre: string;
  cif: string | null;
  direccion: string | null;
  localidad: string | null;
  provincia: string | null;
  codigoPostal: string | null;
  telefono: string | null;
  emailContacto: string | null;
  colorPrimario: string | null;
  colorSecundario: string | null;
  iban: string | null;
  acreedorSepa: string | null;
  inicioEjercicioMes: number;
  inicioEjercicioDia: number;
}

export interface EntidadDetalle {
  id: string;
  tipo: TipoEntidad;
  slug: string;
  estado: EstadoEntidad;
  motivoEstado: string | null;
  finPrueba: string | null;
  logoFicheroId: string | null;
  datos: DatosEntidad;
  creado: string;
  actualizado: string;
}

export interface PerfilResumen {
  id: string;
  codigo: string;
  nombre: string;
  tipo: 'BASE' | 'CARGO' | 'PERSONALIZADO';
  editable: boolean;
}

export interface FichaEntidad {
  entidad: EntidadDetalle;
  perfiles: PerfilResumen[];
}

export interface EntidadListada {
  id: string;
  tipo: TipoEntidad;
  nombre: string;
  localidad: string | null;
  estado: EstadoEntidad;
  finPrueba: string | null;
  creado: string;
}

export interface Pagina<T> {
  elementos: T[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface FiltroEntidades {
  texto?: string;
  tipo?: TipoEntidad | null;
  estado?: EstadoEntidad | null;
  pagina?: number;
  tamano?: number;
}

export interface AltaEntidad {
  tipo: TipoEntidad;
  finPrueba: string | null;
  datos: DatosEntidad;
}

export interface CambioEstado {
  estado: EstadoEntidad;
  motivo: string;
  finPrueba: string | null;
}

const API = '/api/plataforma/entidades';

/** API de plataforma de entidades (solo SuperAdmin; el backend lo comprueba siempre). */
@Injectable({ providedIn: 'root' })
export class EntidadesService {
  private readonly http = inject(HttpClient);

  listar(filtro: FiltroEntidades): Promise<Pagina<EntidadListada>> {
    let params = new HttpParams()
      .set('pagina', String(filtro.pagina ?? 0))
      .set('tamano', String(filtro.tamano ?? 20));
    const texto = filtro.texto?.trim();
    if (texto) params = params.set('texto', texto);
    if (filtro.tipo) params = params.set('tipo', filtro.tipo);
    if (filtro.estado) params = params.set('estado', filtro.estado);
    return firstValueFrom(this.http.get<Pagina<EntidadListada>>(API, { params }));
  }

  ver(id: string): Promise<FichaEntidad> {
    return firstValueFrom(this.http.get<FichaEntidad>(`${API}/${encodeURIComponent(id)}`));
  }

  crear(alta: AltaEntidad): Promise<FichaEntidad> {
    return firstValueFrom(this.http.post<FichaEntidad>(API, alta));
  }

  modificar(id: string, datos: DatosEntidad): Promise<FichaEntidad> {
    return firstValueFrom(this.http.put<FichaEntidad>(`${API}/${encodeURIComponent(id)}`, datos));
  }

  cambiarEstado(id: string, cambio: CambioEstado): Promise<FichaEntidad> {
    return firstValueFrom(
      this.http.post<FichaEntidad>(`${API}/${encodeURIComponent(id)}/estado`, cambio),
    );
  }

  subirLogotipo(id: string, fichero: File): Promise<FichaEntidad> {
    const formulario = new FormData();
    formulario.append('fichero', fichero, fichero.name);
    return firstValueFrom(
      this.http.put<FichaEntidad>(`${API}/${encodeURIComponent(id)}/logotipo`, formulario),
    );
  }

  /** Dirección del logotipo; cambia con cada fichero para no ver uno antiguo en caché. */
  urlLogotipo(entidad: EntidadDetalle): string | null {
    return entidad.logoFicheroId
      ? `${API}/${encodeURIComponent(entidad.id)}/logotipo?v=${entidad.logoFicheroId}`
      : null;
  }
}
