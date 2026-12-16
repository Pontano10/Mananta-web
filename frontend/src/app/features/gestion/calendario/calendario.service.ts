import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Evento, Rango, TipoActo, VisibilidadEvento } from '../../../shared/calendario/calendario';

/** Datos editables de un evento: fechas y horas de Madrid (`aaaa-mm-dd`, `hh:mm`). */
export interface DatosEvento {
  titulo: string;
  tipoActoId: string | null;
  fechaInicio: string;
  horaInicio: string | null;
  fechaFin: string | null;
  horaFin: string | null;
  todoElDia: boolean;
  lugar: string | null;
  descripcion: string | null;
  visibilidad: VisibilidadEvento;
}

const API = '/api/calendario';

/** Gestión del calendario (S22): todos los eventos de la entidad, también los «solo cargos». */
@Injectable({ providedIn: 'root' })
export class CalendarioService {
  private readonly http = inject(HttpClient);

  listar(rango: Rango): Promise<Evento[]> {
    const params = new HttpParams().set('desde', rango.desde).set('hasta', rango.hasta);
    return firstValueFrom(this.http.get<Evento[]>(`${API}/eventos`, { params }));
  }

  detalle(id: string): Promise<Evento> {
    return firstValueFrom(this.http.get<Evento>(`${API}/eventos/${encodeURIComponent(id)}`));
  }

  crear(datos: DatosEvento): Promise<Evento> {
    return firstValueFrom(this.http.post<Evento>(`${API}/eventos`, datos));
  }

  guardar(id: string, datos: DatosEvento): Promise<Evento> {
    return firstValueFrom(this.http.put<Evento>(`${API}/eventos/${encodeURIComponent(id)}`, datos));
  }

  cancelar(id: string): Promise<Evento> {
    return firstValueFrom(
      this.http.post<Evento>(`${API}/eventos/${encodeURIComponent(id)}/cancelar`, null),
    );
  }

  reactivar(id: string): Promise<Evento> {
    return firstValueFrom(
      this.http.post<Evento>(`${API}/eventos/${encodeURIComponent(id)}/reactivar`, null),
    );
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${API}/eventos/${encodeURIComponent(id)}`));
  }

  tiposActo(): Promise<TipoActo[]> {
    return firstValueFrom(this.http.get<TipoActo[]>(`${API}/tipos-acto`));
  }
}
