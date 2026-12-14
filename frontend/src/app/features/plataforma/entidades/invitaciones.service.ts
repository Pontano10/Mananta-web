import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type EstadoAcceso = 'PENDIENTE' | 'ACEPTADO' | 'ANULADO' | 'CADUCADO';
export type EnvioInvitacion = 'ENVIANDO' | 'ENVIADA' | 'FALLIDA' | 'NO_ENVIADA';

/** Invitación (acceso pendiente) de una entidad. */
export interface Invitacion {
  id: string;
  email: string;
  nombre: string | null;
  perfiles: string[];
  estado: EstadoAcceso;
  envio: EnvioInvitacion;
  /** Código de auth-server del último fallo de envío. */
  error: string | null;
  creado: string;
  enviado: string | null;
  caduca: string;
  aceptado: string | null;
}

export interface InvitacionAdministrador {
  email: string;
  nombre: string | null;
}

const API = '/api/plataforma/entidades';

/** Invitaciones del Administrador de una entidad por el SuperAdmin (S09). */
@Injectable({ providedIn: 'root' })
export class InvitacionesService {
  private readonly http = inject(HttpClient);

  listar(entidad: string): Promise<Invitacion[]> {
    return firstValueFrom(this.http.get<Invitacion[]>(this.ruta(entidad)));
  }

  invitarAdministrador(entidad: string, datos: InvitacionAdministrador): Promise<Invitacion> {
    return firstValueFrom(this.http.post<Invitacion>(this.ruta(entidad), datos));
  }

  reenviar(entidad: string, id: string): Promise<Invitacion> {
    return firstValueFrom(
      this.http.post<Invitacion>(`${this.ruta(entidad)}/${encodeURIComponent(id)}/reenviar`, null),
    );
  }

  anular(entidad: string, id: string): Promise<Invitacion> {
    return firstValueFrom(
      this.http.delete<Invitacion>(`${this.ruta(entidad)}/${encodeURIComponent(id)}`),
    );
  }

  private ruta(entidad: string): string {
    return `${API}/${encodeURIComponent(entidad)}/invitaciones`;
  }
}

const FORMATO_FECHA = new Intl.DateTimeFormat('es-ES', {
  timeZone: 'Europe/Madrid',
  dateStyle: 'short',
  timeStyle: 'short',
});

/** Fecha y hora en Europe/Madrid (se guardan en UTC). */
export function fechaHora(instante: string | null): string {
  return instante ? FORMATO_FECHA.format(new Date(instante)) : '';
}
