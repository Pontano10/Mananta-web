import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Invitacion } from '../../plataforma/entidades/invitaciones.service';

export type EstadoMembresia = 'ACTIVA' | 'BLOQUEADA';

/** Persona con acceso a la entidad activa (S13). `id` es el de su membresía. */
export interface UsuarioEntidad {
  id: string;
  nombre: string | null;
  email: string | null;
  perfiles: string[];
  estado: EstadoMembresia;
  desde: string;
  motivo: string | null;
  /** Es la persona que consulta: no puede bloquearse ni retirarse a sí misma. */
  yo: boolean;
  /** Ficha de hermano vinculada (S15), si la hay. */
  hermanoId: string | null;
}

export interface PaginaUsuarios {
  elementos: UsuarioEntidad[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface NuevaInvitacion {
  email: string;
  nombre: string | null;
  perfiles: string[];
}

const USUARIOS = '/api/entidad/usuarios';
const INVITACIONES = '/api/entidad/invitaciones';

/** Usuarios e invitaciones de la entidad activa (S13). */
@Injectable({ providedIn: 'root' })
export class UsuariosService {
  private readonly http = inject(HttpClient);

  /** Con `sinFicha`, solo quien no tiene ficha de hermano vinculada (S15). */
  listar(buscar: string, pagina: number, sinFicha = false): Promise<PaginaUsuarios> {
    let params = new HttpParams().set('pagina', pagina);
    if (buscar.trim()) params = params.set('buscar', buscar.trim());
    if (sinFicha) params = params.set('sinFicha', true);
    return firstValueFrom(this.http.get<PaginaUsuarios>(USUARIOS, { params }));
  }

  cambiarPerfiles(id: string, perfiles: string[]): Promise<UsuarioEntidad> {
    return firstValueFrom(
      this.http.put<UsuarioEntidad>(`${USUARIOS}/${encodeURIComponent(id)}/perfiles`, { perfiles }),
    );
  }

  bloquear(id: string, motivo: string | null): Promise<UsuarioEntidad> {
    return firstValueFrom(
      this.http.post<UsuarioEntidad>(`${USUARIOS}/${encodeURIComponent(id)}/bloquear`, { motivo }),
    );
  }

  desbloquear(id: string): Promise<UsuarioEntidad> {
    return firstValueFrom(
      this.http.post<UsuarioEntidad>(`${USUARIOS}/${encodeURIComponent(id)}/desbloquear`, null),
    );
  }

  retirar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${USUARIOS}/${encodeURIComponent(id)}`));
  }

  invitaciones(): Promise<Invitacion[]> {
    return firstValueFrom(this.http.get<Invitacion[]>(INVITACIONES));
  }

  invitar(datos: NuevaInvitacion): Promise<Invitacion> {
    return firstValueFrom(this.http.post<Invitacion>(INVITACIONES, datos));
  }

  reenviar(id: string): Promise<Invitacion> {
    return firstValueFrom(
      this.http.post<Invitacion>(`${INVITACIONES}/${encodeURIComponent(id)}/reenviar`, null),
    );
  }

  anular(id: string): Promise<Invitacion> {
    return firstValueFrom(
      this.http.delete<Invitacion>(`${INVITACIONES}/${encodeURIComponent(id)}`),
    );
  }
}
