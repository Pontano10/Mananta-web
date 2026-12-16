import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

export type TipoElementoEnvio = 'ACTA' | 'DOCUMENTO';
export type EstadoCorreo = 'PENDIENTE' | 'ENVIANDO' | 'ENVIADO' | 'FALLIDO';

export interface EnvioResumen {
  id: string;
  creado: string;
  asunto: string;
  elementos: number;
  destinatarios: number;
  caducaEl: string;
  revocado: boolean;
}

export interface PaginaEnvios {
  elementos: EnvioResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface ElementoEnvio {
  orden: number;
  tipo: TipoElementoEnvio;
  referencia: string;
  titulo: string;
  disponible: boolean;
}

export interface DestinatarioEnvio {
  id: string;
  numero: number;
  nombre: string;
  correo: EstadoCorreo | null;
  caducaEl: string;
  revocadoEn: string | null;
  primerAcceso: string | null;
  ultimoAcceso: string | null;
  consultas: number;
  descargas: number;
}

export interface EnvioDetalle {
  id: string;
  creado: string;
  asunto: string;
  mensaje: string | null;
  diasValidez: number;
  caducaEl: string;
  revocadoEn: string | null;
  elementos: ElementoEnvio[];
  destinatarios: DestinatarioEnvio[];
}

export interface DestinatariosEnvio {
  destino: 'TODOS' | 'SELECCION';
  perfiles: string[];
  hermanos: string[];
}

export interface DatosEnvio {
  id: string;
  asunto: string;
  mensaje: string;
  dias: number;
  elementos: { tipo: TipoElementoEnvio; id: string }[];
  destinatarios: DestinatariosEnvio;
}

export interface AlcanceEnvio {
  hermanos: number;
  conCorreo: number;
  sinCorreo: { numero: number; nombre: string }[];
}

/** Lo que muestra la página pública de un enlace (S26). */
export interface EnlaceVista {
  entidad: string;
  tipoEntidad: 'CORPORACION' | 'COFRADIA';
  nombreSede: string | null;
  colorPrimario: string | null;
  nombre: string | null;
  asunto: string;
  mensaje: string | null;
  caducaEl: string;
  elementos: { orden: number; tipo: TipoElementoEnvio; titulo: string; disponible: boolean }[];
}

export const DIAS_POR_DEFECTO = 30;

const API = '/api/secretaria/envios';

function ruta(id: string): string {
  return `${API}/${encodeURIComponent(id)}`;
}

/** Envíos de actas y documentos con enlace seguro (S26). */
@Injectable({ providedIn: 'root' })
export class EnviosService {
  private readonly http = inject(HttpClient);

  listar(pagina: number): Promise<PaginaEnvios> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(this.http.get<PaginaEnvios>(API, { params }));
  }

  detalle(id: string): Promise<EnvioDetalle> {
    return firstValueFrom(this.http.get<EnvioDetalle>(ruta(id)));
  }

  alcance(destinatarios: DestinatariosEnvio): Promise<AlcanceEnvio> {
    return firstValueFrom(this.http.post<AlcanceEnvio>(`${API}/alcance`, destinatarios));
  }

  crear(datos: DatosEnvio): Promise<EnvioDetalle> {
    return firstValueFrom(this.http.post<EnvioDetalle>(API, datos));
  }

  revocar(id: string): Promise<EnvioDetalle> {
    return firstValueFrom(this.http.post<EnvioDetalle>(`${ruta(id)}/revocar`, null));
  }

  revocarDestinatario(id: string, destinatario: string): Promise<EnvioDetalle> {
    return firstValueFrom(
      this.http.post<EnvioDetalle>(
        `${ruta(id)}/destinatarios/${encodeURIComponent(destinatario)}/revocar`,
        null,
      ),
    );
  }

  reenviar(id: string, destinatario: string): Promise<EnvioDetalle> {
    return firstValueFrom(
      this.http.post<EnvioDetalle>(
        `${ruta(id)}/destinatarios/${encodeURIComponent(destinatario)}/reenviar`,
        null,
      ),
    );
  }
}

/** Servicio de la página pública de un enlace: sin sesión, el token va en el cuerpo (nunca en la URL). */
@Injectable({ providedIn: 'root' })
export class EnlacesPublicosService {
  private readonly http = inject(HttpClient);

  consultar(token: string): Promise<EnlaceVista> {
    return firstValueFrom(this.http.post<EnlaceVista>('/api/enlaces/consultar', { token }));
  }

  async descargar(token: string, elemento: number): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.post(
        '/api/enlaces/descargar',
        { token, elemento },
        {
          observe: 'response',
          responseType: 'blob',
        },
      ),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, 'documento'));
  }
}

/** Token del enlace: el fragmento de la dirección (no viaja al servidor ni en `Referer`). */
export function tokenDeFragmento(fragmento: string | null | undefined): string | null {
  const limpio = (fragmento ?? '').replace(/^#/, '').trim();
  return /^[A-Za-z0-9_-]{43}$/.test(limpio) ? limpio : null;
}
