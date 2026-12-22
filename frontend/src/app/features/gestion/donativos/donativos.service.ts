import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

const API = '/api/donativos';

export type NaturalezaDonante = 'FISICA' | 'JURIDICA';
export type TipoDonativo = 'DINERARIO' | 'ESPECIE';
export type MedioDonativo = 'EFECTIVO' | 'TRANSFERENCIA';
export type EstadoDonativo = 'VIGENTE' | 'ANULADO';
export type RegimenDonativos = 'IGLESIA_CATOLICA' | 'LEY_49_2002' | 'NO_ACOGIDA';
export const REGIMENES: readonly RegimenDonativos[] = [
  'IGLESIA_CATOLICA',
  'LEY_49_2002',
  'NO_ACOGIDA',
];

/** Donante (S41). En las listas, el NIF va enmascarado y sin domicilio. */
export interface Donante {
  id: string;
  hermanoId: string | null;
  naturaleza: NaturalezaDonante;
  nombre: string;
  apellido1: string | null;
  apellido2: string | null;
  nombreCompleto: string;
  nif: string;
  domicilio: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  correo: string | null;
  nota: string | null;
  archivado: boolean;
  donativos: number;
  version: number;
}

export interface PaginaDonantes {
  elementos: Donante[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface DatosDonante {
  naturaleza: NaturalezaDonante;
  nombre: string;
  apellido1: string | null;
  apellido2: string | null;
  nif: string;
  domicilio: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  correo: string | null;
  nota: string | null;
  version?: number;
}

export interface HermanoBuscado {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string | null;
  apellido2: string | null;
}

export interface Donativo {
  id: string;
  donanteId: string;
  donante: string;
  fecha: string;
  tipo: TipoDonativo;
  importe: number;
  medio: MedioDonativo | null;
  enLibro: boolean;
  descripcion: string | null;
  documento: string | null;
  concepto: string | null;
  estado: EstadoDonativo;
  motivo: string | null;
  anulado: string | null;
}

export interface PaginaDonativos {
  elementos: Donativo[];
  pagina: number;
  tamano: number;
  total: number;
  importeVigente: number;
}

export interface DatosDonativo {
  donanteId: string;
  fecha: string;
  tipo: TipoDonativo;
  importe: string;
  medio: MedioDonativo | null;
  yaEnLibro: boolean;
  descripcion: string | null;
  documento: string | null;
  concepto: string | null;
  /** Confirma registrarlo en un año cuyo modelo 182 ya se generó (E10). */
  confirmarDeclarado?: boolean;
}

export interface ConfiguracionDonativos {
  regimen: RegimenDonativos | null;
  destino: string | null;
  localidadFirma: string | null;
  firmanteNombre: string | null;
  firmanteCargo: string | null;
  contactoNombre: string | null;
  contactoTelefono: string | null;
  cifEntidad: boolean;
  completa: boolean;
  version: number;
}

export interface DatosConfiguracionDonativos {
  regimen: RegimenDonativos;
  destino: string;
  localidadFirma: string;
  firmanteNombre: string;
  firmanteCargo: string;
  contactoNombre: string | null;
  contactoTelefono: string | null;
  version: number;
}

export interface FilaCertificado {
  donanteId: string;
  nombre: string;
  nif: string;
  donativos: number;
  total: number;
}

export interface ResumenCertificados {
  anio: number;
  configurada: boolean;
  donantes: FilaCertificado[];
  total: number;
}

export type TipoDeclaracion182 = 'ORDINARIA' | 'SUSTITUTIVA';

/** Un declarado en la revisión del modelo 182 (S42), con el NIF enmascarado. */
export interface FilaModelo182 {
  donanteId: string;
  nombre: string;
  nif: string;
  naturaleza: NaturalezaDonante;
  provincia: string | null;
  dinerario: number;
  especie: number;
  porcentaje: number;
  recurrente: boolean;
}

/** Error o aviso de la revisión: código estable y, si es de un donante, su nombre. */
export interface IncidenciaModelo182 {
  codigo: string;
  donanteId: string | null;
  nombre: string | null;
}

export interface GeneracionModelo182 {
  generado: string;
  justificante: string;
  tipo: TipoDeclaracion182;
  justificanteAnterior: string | null;
  registros: number;
  importe: number;
}

export interface RevisionModelo182 {
  anio: number;
  regimen: RegimenDonativos | null;
  nifDeclarante: string | null;
  denominacion: string;
  declarados: FilaModelo182[];
  totalDinerario: number;
  totalEspecie: number;
  registros: number;
  errores: IncidenciaModelo182[];
  avisos: IncidenciaModelo182[];
  generable: boolean;
  justificantePropuesto: string;
  historial: GeneracionModelo182[];
}

export interface DatosFicheroModelo182 {
  justificante: string;
  tipo: TipoDeclaracion182;
  justificanteAnterior: string | null;
}

/** API de Donativos (S41 y S42): donantes, donativos, certificados y modelo 182. */
@Injectable({ providedIn: 'root' })
export class DonativosService {
  private readonly http = inject(HttpClient);

  donantes(texto: string, archivados: boolean, pagina: number): Promise<PaginaDonantes> {
    let params = new HttpParams().set('archivados', archivados).set('pagina', pagina);
    if (texto) params = params.set('texto', texto);
    return firstValueFrom(this.http.get<PaginaDonantes>(`${API}/donantes`, { params }));
  }

  donante(id: string): Promise<Donante> {
    return firstValueFrom(this.http.get<Donante>(`${API}/donantes/${id}`));
  }

  crearDonante(datos: DatosDonante): Promise<Donante> {
    return firstValueFrom(this.http.post<Donante>(`${API}/donantes`, datos));
  }

  donanteDesdeHermano(hermanoId: string): Promise<Donante> {
    return firstValueFrom(
      this.http.post<Donante>(`${API}/donantes/desde-hermano/${hermanoId}`, null),
    );
  }

  modificarDonante(id: string, datos: DatosDonante): Promise<Donante> {
    return firstValueFrom(this.http.put<Donante>(`${API}/donantes/${id}`, datos));
  }

  archivarDonante(id: string, archivar: boolean): Promise<Donante> {
    const accion = archivar ? 'archivar' : 'recuperar';
    return firstValueFrom(this.http.post<Donante>(`${API}/donantes/${id}/${accion}`, null));
  }

  borrarDonante(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${API}/donantes/${id}`));
  }

  buscarHermanos(texto: string): Promise<HermanoBuscado[]> {
    const params = new HttpParams().set('buscar', texto);
    return firstValueFrom(this.http.get<HermanoBuscado[]>(`${API}/hermanos`, { params }));
  }

  donativos(anio: number | null, donante: string | null, pagina: number): Promise<PaginaDonativos> {
    let params = new HttpParams().set('pagina', pagina);
    if (anio) params = params.set('anio', anio);
    if (donante) params = params.set('donante', donante);
    return firstValueFrom(this.http.get<PaginaDonativos>(`${API}/donativos`, { params }));
  }

  registrar(datos: DatosDonativo): Promise<Donativo> {
    return firstValueFrom(this.http.post<Donativo>(`${API}/donativos`, datos));
  }

  anular(id: string, motivo: string, confirmarDeclarado = false): Promise<Donativo> {
    return firstValueFrom(
      this.http.post<Donativo>(`${API}/donativos/${id}/anular`, { motivo, confirmarDeclarado }),
    );
  }

  configuracion(): Promise<ConfiguracionDonativos> {
    return firstValueFrom(this.http.get<ConfiguracionDonativos>(`${API}/configuracion`));
  }

  guardarConfiguracion(datos: DatosConfiguracionDonativos): Promise<ConfiguracionDonativos> {
    return firstValueFrom(this.http.put<ConfiguracionDonativos>(`${API}/configuracion`, datos));
  }

  resumen(anio: number): Promise<ResumenCertificados> {
    const params = new HttpParams().set('anio', anio);
    return firstValueFrom(this.http.get<ResumenCertificados>(`${API}/certificados`, { params }));
  }

  /** Descarga el certificado de un donante y lo guarda. */
  descargarCertificado(anio: number, donanteId: string): Promise<void> {
    return this.descargar(
      `${API}/certificados/${anio}/donantes/${donanteId}`,
      `donativos-${anio}.pdf`,
    );
  }

  /** Descarga todos los certificados del año en un ZIP y lo guarda. */
  descargarZip(anio: number): Promise<void> {
    return this.descargar(`${API}/certificados/${anio}/zip`, `certificados-donativos-${anio}.zip`);
  }

  /** Revisión previa del modelo 182 de un año (S42). */
  revisionModelo182(anio: number): Promise<RevisionModelo182> {
    const params = new HttpParams().set('anio', anio);
    return firstValueFrom(this.http.get<RevisionModelo182>(`${API}/modelo-182`, { params }));
  }

  /** Genera el fichero del modelo 182 y lo guarda. */
  async generarModelo182(anio: number, datos: DatosFicheroModelo182): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.post(`${API}/modelo-182/${anio}/fichero`, datos, {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(
      respuesta.body ?? new Blob(),
      nombreDeDescarga(respuesta, `modelo182-${anio}-${datos.justificante}.txt`),
    );
  }

  private async descargar(url: string, porDefecto: string): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get(url, { observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, porDefecto));
  }
}
