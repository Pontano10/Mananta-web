import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { TipoActo } from '../../../shared/calendario/calendario';
import { HermanoDestinatario, PerfilDestinatario } from '../tablon/tablon.service';

export type EstadoConvocatoria = 'BORRADOR' | 'CONVOCADA' | 'CELEBRADA' | 'CANCELADA';
export const ESTADOS_CONVOCATORIA: readonly EstadoConvocatoria[] = [
  'BORRADOR',
  'CONVOCADA',
  'CELEBRADA',
  'CANCELADA',
];
export type DestinoConvocatoria = 'TODOS' | 'SELECCION';
export type Asistencia = 'PRESENTE' | 'AUSENTE' | 'EXCUSADO';
export const ASISTENCIAS: readonly Asistencia[] = ['PRESENTE', 'AUSENTE', 'EXCUSADO'];
export type Confirmacion = 'SI' | 'NO';
export type ResultadoQuorum = 'PRIMERA' | 'SEGUNDA' | 'SIN_QUORUM';

export interface ConvocatoriaResumen {
  id: string;
  titulo: string;
  tipoActo: TipoActo | null;
  fecha: string;
  horaPrimera: string;
  horaSegunda: string | null;
  primera: string;
  lugar: string | null;
  estado: EstadoConvocatoria;
  destino: DestinoConvocatoria;
  convocados: number;
  presentes: number;
}

export interface PaginaConvocatorias {
  elementos: ConvocatoriaResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

/** Quórum: `quorumPrimera` nulo = mitad más uno; `requeridosSegunda` nulo si no hay segunda. */
export interface Quorum {
  convocados: number;
  presentes: number;
  excusados: number;
  quorumPrimera: number | null;
  quorumSegunda: number;
  requeridosPrimera: number;
  requeridosSegunda: number | null;
  resultado: ResultadoQuorum;
}

export interface ConvocatoriaDetalle {
  id: string;
  titulo: string;
  tipoActo: TipoActo | null;
  fecha: string;
  horaPrimera: string;
  horaSegunda: string | null;
  primera: string;
  segunda: string | null;
  lugar: string | null;
  observaciones: string | null;
  puntos: string[];
  destino: DestinoConvocatoria;
  perfiles: PerfilDestinatario[];
  hermanos: HermanoDestinatario[];
  estado: EstadoConvocatoria;
  eventoId: string | null;
  quorum: Quorum;
  asistenciaAbierta: boolean;
  avisosCambio: number;
  convocadaEn: string | null;
  celebradaEn: string | null;
  canceladaEn: string | null;
  creado: string;
  actualizado: string;
  /** Acta de la convocatoria, si ya la tiene (S25). */
  actaId: string | null;
}

/** Un convocado: nunca lleva su dirección de correo. */
export interface Convocado {
  id: string;
  hermanoId: string | null;
  numero: number | null;
  nombre: string;
  conCorreo: boolean;
  recibidaEn: string | null;
  confirmacion: Confirmacion | null;
  asistencia: Asistencia;
}

export interface DatosConvocatoria {
  tipoActoId: string;
  titulo: string | null;
  fecha: string;
  horaPrimera: string;
  horaSegunda: string | null;
  lugar: string | null;
  observaciones: string | null;
  puntos: string[];
  destino: DestinoConvocatoria;
  perfiles: string[];
  hermanos: string[];
}

export interface AlcanceConvocatoria {
  convocados: number;
  correos: number;
  sinCorreo: number;
  pendientes: number;
}

export interface ResultadoEnvio {
  correos: number;
}

const API = '/api/secretaria';

function ruta(id: string): string {
  return `${API}/convocatorias/${encodeURIComponent(id)}`;
}

/** Convocatorias de Secretaría (S24). */
@Injectable({ providedIn: 'root' })
export class ConvocatoriasService {
  private readonly http = inject(HttpClient);

  listar(
    estado: EstadoConvocatoria | null,
    anio: number | null,
    pagina: number,
  ): Promise<PaginaConvocatorias> {
    let params = new HttpParams().set('pagina', pagina);
    if (estado) params = params.set('estado', estado);
    if (anio) params = params.set('anio', anio);
    return firstValueFrom(this.http.get<PaginaConvocatorias>(`${API}/convocatorias`, { params }));
  }

  detalle(id: string): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(this.http.get<ConvocatoriaDetalle>(ruta(id)));
  }

  convocados(id: string): Promise<Convocado[]> {
    return firstValueFrom(this.http.get<Convocado[]>(`${ruta(id)}/convocados`));
  }

  alcance(id: string): Promise<AlcanceConvocatoria> {
    return firstValueFrom(this.http.get<AlcanceConvocatoria>(`${ruta(id)}/alcance`));
  }

  crear(datos: DatosConvocatoria): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(this.http.post<ConvocatoriaDetalle>(`${API}/convocatorias`, datos));
  }

  guardar(id: string, datos: DatosConvocatoria): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(this.http.put<ConvocatoriaDetalle>(ruta(id), datos));
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(ruta(id)));
  }

  convocar(id: string): Promise<ResultadoEnvio> {
    return firstValueFrom(this.http.post<ResultadoEnvio>(`${ruta(id)}/convocar`, null));
  }

  reenviar(id: string): Promise<ResultadoEnvio> {
    return firstValueFrom(this.http.post<ResultadoEnvio>(`${ruta(id)}/reenviar`, null));
  }

  avisarCambio(id: string): Promise<ResultadoEnvio> {
    return firstValueFrom(this.http.post<ResultadoEnvio>(`${ruta(id)}/avisar-cambio`, null));
  }

  anadirConvocados(id: string, hermanos: string[]): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(
      this.http.post<ConvocatoriaDetalle>(`${ruta(id)}/convocados`, { hermanos }),
    );
  }

  cancelar(id: string, avisar: boolean): Promise<ResultadoEnvio> {
    return firstValueFrom(this.http.post<ResultadoEnvio>(`${ruta(id)}/cancelar`, { avisar }));
  }

  marcar(id: string, cambios: { convocadoId: string; asistencia: Asistencia }[]) {
    return firstValueFrom(
      this.http.put<ConvocatoriaDetalle>(`${ruta(id)}/asistencia`, { cambios }),
    );
  }

  cambiarQuorum(
    id: string,
    quorumPrimera: number | null,
    quorumSegunda: number,
  ): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(
      this.http.put<ConvocatoriaDetalle>(`${ruta(id)}/quorum`, { quorumPrimera, quorumSegunda }),
    );
  }

  cerrarAsistencia(id: string): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(
      this.http.post<ConvocatoriaDetalle>(`${ruta(id)}/cerrar-asistencia`, null),
    );
  }

  reabrirAsistencia(id: string): Promise<ConvocatoriaDetalle> {
    return firstValueFrom(
      this.http.post<ConvocatoriaDetalle>(`${ruta(id)}/reabrir-asistencia`, null),
    );
  }

  tiposActo(): Promise<TipoActo[]> {
    return firstValueFrom(this.http.get<TipoActo[]>(`${API}/tipos-acto`));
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

/** «martes, 10 de marzo de 2030» a partir de `aaaa-mm-dd`. */
export function fechaLarga(fecha: string): string {
  const [a, m, d] = fecha.split('-').map(Number);
  return new Intl.DateTimeFormat('es-ES', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(a, m - 1, d)));
}

/** «20:00» a partir de «20:00:00». */
export function hora(valor: string | null): string {
  return valor ? valor.slice(0, 5) : '';
}
