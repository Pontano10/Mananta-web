import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../shared/descarga/descarga';

/** Antigüedad según la regla de la entidad (S16). */
export interface Antiguedad {
  desde: string;
  anios: number;
  meses: number;
}

/** Otro hermano citado en el portal (mi pagador o un dependiente), solo con número y nombre. */
export interface PersonaPortal {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
}

export type EstadoSolicitud = 'PENDIENTE' | 'APLICADA' | 'RECHAZADA' | 'ANULADA';

/** Campos de la ficha que el hermano puede pedir cambiar (el resto, en el comentario). */
export type CampoSolicitud =
  'email' | 'telefono' | 'direccion' | 'codigoPostal' | 'localidad' | 'provincia';
export const CAMPOS_SOLICITUD: readonly CampoSolicitud[] = [
  'email',
  'telefono',
  'direccion',
  'codigoPostal',
  'localidad',
  'provincia',
];

/** Mi última solicitud de cambio de datos. */
export interface SolicitudPortal {
  id: string;
  estado: EstadoSolicitud;
  campos: CampoSolicitud[];
  comentario: string | null;
  creadaEn: string;
  resueltaEn: string | null;
  motivoRechazo: string | null;
}

/** Resumen del inicio; sin ficha vinculada, `ficha` es null. */
export interface InicioPortal {
  ficha: PersonaPortal | null;
  pagador: PersonaPortal | null;
  dependientes: PersonaPortal[];
  solicitud: SolicitudPortal | null;
}

/** Mi ficha, con DNI e IBAN enmascarados (4 últimos). */
export interface MisDatos {
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  dniFinal: string | null;
  fechaNacimiento: string | null;
  fechaAlta: string;
  antiguedad: Antiguedad;
  categoria: string | null;
  email: string | null;
  telefono: string | null;
  direccion: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  provincia: string | null;
  ibanFinal: string | null;
  mandatoVigente: boolean;
  pagador: PersonaPortal | null;
}

/** Hermano del que soy pagador, con datos reducidos. */
export interface Dependiente {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  fechaNacimiento: string | null;
  fechaAlta: string;
  antiguedad: Antiguedad;
  categoria: string | null;
}

/** Cambio que se pide: campo ausente = sin cambio; null = quitar el dato. */
export type DatosSolicitud = Partial<Record<CampoSolicitud, string | null>> & {
  comentario?: string | null;
};

/** Datos de la cláusula informativa de protección de datos de la entidad (S44). */
export interface ClausulaPrivacidad {
  responsable: string;
  cif: string | null;
  domicilio: string | null;
  contacto: string | null;
  tipo: 'CORPORACION' | 'COFRADIA';
  modulosOpcionales: string[];
  encargado: string;
  contactoEncargado: string | null;
}

/** Portal del hermano (S20): todo es de la persona de la sesión; el servidor decide cuál es su ficha. */
@Injectable({ providedIn: 'root' })
export class PortalService {
  private readonly http = inject(HttpClient);

  inicio(): Promise<InicioPortal> {
    return firstValueFrom(this.http.get<InicioPortal>('/api/portal/inicio'));
  }

  misDatos(): Promise<MisDatos> {
    return firstValueFrom(this.http.get<MisDatos>('/api/portal/mis-datos'));
  }

  /** Todos mis datos en la entidad, en JSON (S44). Lo guarda el navegador. */
  async descargarMisDatos(): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get('/api/portal/mis-datos/exportacion', {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, 'mis-datos.json'));
  }

  /** Datos de la cláusula de protección de datos de la entidad (S44). */
  clausula(): Promise<ClausulaPrivacidad> {
    return firstValueFrom(this.http.get<ClausulaPrivacidad>('/api/entidad/privacidad/clausula'));
  }

  familia(): Promise<Dependiente[]> {
    return firstValueFrom(this.http.get<Dependiente[]>('/api/portal/familia'));
  }

  dependiente(id: string): Promise<Dependiente> {
    return firstValueFrom(
      this.http.get<Dependiente>(`/api/portal/familia/${encodeURIComponent(id)}`),
    );
  }

  /** Mi última solicitud, o null si no he enviado ninguna (204). */
  async solicitud(): Promise<SolicitudPortal | null> {
    return (
      (await firstValueFrom(this.http.get<SolicitudPortal | null>('/api/portal/solicitud'))) ?? null
    );
  }

  pedir(datos: DatosSolicitud): Promise<SolicitudPortal> {
    return firstValueFrom(this.http.post<SolicitudPortal>('/api/portal/solicitud', datos));
  }

  anular(id: string): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(`/api/portal/solicitud/${encodeURIComponent(id)}`),
    );
  }
}

/** «Nombre Apellido1 Apellido2», como se saluda en el portal. */
export function nombrePersona(
  p: Pick<PersonaPortal, 'nombre' | 'apellido1' | 'apellido2'>,
): string {
  return [p.nombre, p.apellido1, p.apellido2].filter((x) => !!x).join(' ');
}

/** Clave de traducción de cada campo de la solicitud (las de la ficha del censo). */
export function claveCampo(campo: string): string {
  const claves: Record<string, string> = {
    email: 'censo.campo.email',
    telefono: 'censo.campo.telefono',
    direccion: 'censo.campo.direccion',
    codigoPostal: 'censo.campo.codigo_postal',
    localidad: 'censo.campo.localidad',
    provincia: 'censo.campo.provincia',
  };
  return claves[campo] ?? campo;
}

/** Fecha ISO (día) como dd/mm/aaaa. */
export function fechaCorta(iso: string | null): string {
  if (!iso) return '';
  const [a, m, d] = iso.slice(0, 10).split('-');
  return `${d}/${m}/${a}`;
}

/** Instante ISO como fecha en Europe/Madrid. */
export function fechaHora(iso: string | null): string {
  if (!iso) return '';
  return new Intl.DateTimeFormat('es-ES', {
    timeZone: 'Europe/Madrid',
    dateStyle: 'short',
    timeStyle: 'short',
  }).format(new Date(iso));
}
