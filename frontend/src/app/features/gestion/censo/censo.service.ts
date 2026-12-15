import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Invitacion } from '../../plataforma/entidades/invitaciones.service';

export type Sexo = 'MUJER' | 'HOMBRE' | 'OTRO';
export type EstadoHermano = 'ACTIVO' | 'BAJA';
export type EstadoAccesoHermano =
  'SIN_ACCESO' | 'INVITACION_PENDIENTE' | 'CON_ACCESO' | 'BLOQUEADO';

/** Acceso a la aplicación vinculado a una ficha. */
export interface AccesoHermano {
  estado: EstadoAccesoHermano;
  membresiaId: string | null;
  invitacionId: string | null;
  email: string | null;
  perfiles: string[];
  caduca: string | null;
}

/** Fila del censo: sin datos sensibles. */
export interface HermanoListado {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  estado: EstadoHermano;
  email: string | null;
  acceso: EstadoAccesoHermano;
}

export interface PaginaHermanos {
  elementos: HermanoListado[];
  pagina: number;
  tamano: number;
  total: number;
}

/** Ficha completa. El IBAN nunca llega entero: solo sus cuatro últimos caracteres. */
export interface FichaHermano {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  dni: string | null;
  fechaNacimiento: string | null;
  sexo: Sexo | null;
  fechaAlta: string;
  estado: EstadoHermano;
  email: string | null;
  telefono: string | null;
  direccion: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  provincia: string | null;
  ibanFinal: string | null;
  observaciones: string | null;
  actualizado: string;
  acceso: AccesoHermano;
}

/** Datos de alta o edición. En la edición, `iban` vacío deja la cuenta que hay. */
export interface DatosHermano {
  numero: number | null;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  dni: string | null;
  fechaNacimiento: string | null;
  sexo: Sexo | null;
  fechaAlta: string | null;
  email: string | null;
  telefono: string | null;
  direccion: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  provincia: string | null;
  iban: string | null;
  quitarIban: boolean;
  observaciones: string | null;
}

const HERMANOS = '/api/censo/hermanos';

/** Fichas del censo de la entidad activa (S15). */
@Injectable({ providedIn: 'root' })
export class CensoService {
  private readonly http = inject(HttpClient);

  listar(buscar: string, pagina: number): Promise<PaginaHermanos> {
    let params = new HttpParams().set('pagina', pagina);
    if (buscar.trim()) params = params.set('buscar', buscar.trim());
    return firstValueFrom(this.http.get<PaginaHermanos>(HERMANOS, { params }));
  }

  ver(id: string): Promise<FichaHermano> {
    return firstValueFrom(this.http.get<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}`));
  }

  async siguienteNumero(): Promise<number> {
    const r = await firstValueFrom(
      this.http.get<{ numero: number }>(`${HERMANOS}/siguiente-numero`),
    );
    return r.numero;
  }

  crear(datos: DatosHermano): Promise<FichaHermano> {
    return firstValueFrom(this.http.post<FichaHermano>(HERMANOS, datos));
  }

  guardar(id: string, datos: DatosHermano): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.put<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}`, datos),
    );
  }

  darAcceso(id: string, perfiles: string[]): Promise<Invitacion> {
    return firstValueFrom(
      this.http.post<Invitacion>(`${HERMANOS}/${encodeURIComponent(id)}/acceso`, { perfiles }),
    );
  }

  vincular(id: string, membresiaId: string): Promise<AccesoHermano> {
    return firstValueFrom(
      this.http.put<AccesoHermano>(`${HERMANOS}/${encodeURIComponent(id)}/acceso`, {
        membresiaId,
      }),
    );
  }

  desvincular(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${HERMANOS}/${encodeURIComponent(id)}/acceso`));
  }
}

/** «Apellido1 Apellido2, Nombre», como se ordena un censo. */
export function nombreCompleto(
  h: Pick<HermanoListado, 'nombre' | 'apellido1' | 'apellido2'>,
): string {
  const apellidos = [h.apellido1, h.apellido2].filter((a) => !!a).join(' ');
  return `${apellidos}, ${h.nombre}`;
}
