import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';
import { ModuloOpcional } from '../../../core/sesion/yo';
import { ReglaAntiguedad } from '../censo/censo.service';

const API = '/api/entidad/configuracion';

/** Configuración de la entidad activa tal como la ve su Administrador (S10). */
export interface ConfiguracionEntidad {
  tipo: 'CORPORACION' | 'COFRADIA';
  nombre: string;
  cif: string | null;
  direccion: string | null;
  localidad: string | null;
  provincia: string | null;
  codigoPostal: string | null;
  telefono: string | null;
  emailContacto: string | null;
  emailRespuesta: string | null;
  colorPrimario: string | null;
  colorSecundario: string | null;
  /** Cuatro últimos caracteres del IBAN guardado: el IBAN completo nunca llega al navegador. */
  ibanFinal: string | null;
  acreedorSepa: string | null;
  inicioEjercicioMes: number;
  inicioEjercicioDia: number;
  /** Nombre propio de la sede (S11); `null` usa el del tipo. */
  nombreSede: string | null;
  logoUrl: string | null;
  modulos: { modulo: ModuloOpcional; activo: boolean }[];
  /** Cómo cuenta la antigüedad de quien vuelve tras una baja (S16). */
  reglaAntiguedad: ReglaAntiguedad;
}

/** Lo que se envía al guardar. Tipo, nombre y CIF no se pueden cambiar desde aquí. */
export interface CambiosConfiguracion {
  direccion: string | null;
  localidad: string | null;
  provincia: string | null;
  codigoPostal: string | null;
  telefono: string | null;
  emailContacto: string | null;
  emailRespuesta: string | null;
  colorPrimario: string | null;
  colorSecundario: string | null;
  /** IBAN nuevo; `null` deja el guardado como está. */
  iban: string | null;
  quitarIban: boolean;
  acreedorSepa: string | null;
  inicioEjercicioMes: number;
  inicioEjercicioDia: number;
  nombreSede: string | null;
}

@Injectable({ providedIn: 'root' })
export class ConfiguracionService {
  private readonly http = inject(HttpClient);

  ver(): Promise<ConfiguracionEntidad> {
    return firstValueFrom(this.http.get<ConfiguracionEntidad>(API));
  }

  /** Registro de actividades de tratamiento en PDF (RGPD art. 30, S44). Lo guarda el navegador. */
  async descargarRegistroActividades(): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get('/api/entidad/privacidad/registro-actividades', {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(
      respuesta.body ?? new Blob(),
      nombreDeDescarga(respuesta, 'registro-actividades-tratamiento.pdf'),
    );
  }

  guardar(cambios: CambiosConfiguracion): Promise<ConfiguracionEntidad> {
    return firstValueFrom(this.http.put<ConfiguracionEntidad>(API, cambios));
  }

  subirLogotipo(fichero: File): Promise<ConfiguracionEntidad> {
    const formulario = new FormData();
    formulario.append('fichero', fichero, fichero.name);
    return firstValueFrom(this.http.put<ConfiguracionEntidad>(`${API}/logotipo`, formulario));
  }

  quitarLogotipo(): Promise<ConfiguracionEntidad> {
    return firstValueFrom(this.http.delete<ConfiguracionEntidad>(`${API}/logotipo`));
  }

  cambiarReglaAntiguedad(regla: ReglaAntiguedad): Promise<ConfiguracionEntidad> {
    return firstValueFrom(this.http.put<ConfiguracionEntidad>(`${API}/antiguedad`, { regla }));
  }

  cambiarModulo(modulo: ModuloOpcional, activo: boolean): Promise<ConfiguracionEntidad> {
    return firstValueFrom(
      this.http.put<ConfiguracionEntidad>(`${API}/modulos/${modulo}`, { activo }),
    );
  }
}
