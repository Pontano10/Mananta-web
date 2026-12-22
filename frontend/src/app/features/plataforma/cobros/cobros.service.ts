import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

export { euros } from '../../../shared/tramos-plan/tramos-plan';

export interface AcreedorMananta {
  nombre: string | null;
  ibanFinal: string | null;
  identificador: string | null;
  completo: boolean;
}

export interface DatosAcreedor {
  nombre: string;
  iban: string | null;
  identificador: string;
}

export type EstadoMandato = 'VIGENTE' | 'CANCELADO';

export interface MandatoEntidad {
  id: string;
  referencia: string;
  titular: string;
  ibanFinal: string;
  fechaFirma: string;
  estado: EstadoMandato;
  fechaUltimoCobro: string | null;
  caducado: boolean;
  motivoCancelacion: string | null;
  creado: string;
}

export interface MandatosEntidad {
  vigente: MandatoEntidad | null;
  historial: MandatoEntidad[];
  referenciaSugerida: string;
  titularSugerido: string;
}

export interface DatosMandato {
  titular: string;
  iban: string;
  referencia: string;
  fechaFirma: string;
}

export interface ConfiguracionCobros {
  mesSugerido: string;
  mesMaximo: string;
  fechaMinima: string;
  fechaSugerida: string;
  acreedorCompleto: boolean;
}

export type Secuencia = 'FRST' | 'RCUR';

export interface CuotaPrevista {
  mes: string;
  importe: number;
  plan: string;
  hermanos: number;
  nueva: boolean;
}

export interface CargoPrevisto {
  entidadId: string;
  entidad: string;
  secuencia: Secuencia;
  mandatoReferencia: string;
  ibanFinal: string;
  cuotas: CuotaPrevista[];
  importe: number;
}

export type MotivoExclusion =
  | 'EN_PRUEBA'
  | 'SUSPENDIDA'
  | 'ANTES_DEL_PRIMER_MES'
  | 'SIN_PLAN'
  | 'CUOTA_CERO'
  | 'SIN_MANDATO'
  | 'MANDATO_CADUCADO'
  | 'CUOTAS_DEVUELTAS'
  | 'YA_INCLUIDA';

export interface EntidadExcluida {
  entidadId: string;
  entidad: string;
  motivo: MotivoExclusion;
  desde: string | null;
}

export interface VistaPreviaCobro {
  mes: string;
  fechaCobro: string;
  cargos: CargoPrevisto[];
  excluidas: EntidadExcluida[];
  cuotas: number;
  total: number;
}

export type EstadoRemesaCobro = 'GENERADA' | 'CARGADA' | 'ANULADA';

export interface RemesaCobro {
  id: string;
  referencia: string;
  mes: string;
  fechaCobro: string;
  estado: EstadoRemesaCobro;
  adeudos: number;
  cuotas: number;
  total: number;
  devueltos: number;
  importeDevuelto: number;
  creado: string;
}

export interface PaginaRemesasCobro {
  elementos: RemesaCobro[];
  total: number;
  pagina: number;
  tamano: number;
}

export interface AdeudoCobro {
  id: string;
  entidadId: string;
  titular: string;
  secuencia: Secuencia;
  mandatoReferencia: string;
  ibanFinal: string;
  concepto: string;
  importe: number;
  meses: string[];
  devueltoFecha: string | null;
  devueltoMotivo: string | null;
}

export interface DetalleRemesaCobro {
  remesa: RemesaCobro;
  descargada: string | null;
  cargada: string | null;
  anulada: string | null;
  motivoAnulacion: string | null;
  adeudos: AdeudoCobro[];
}

export type EstadoCuota = 'PENDIENTE' | 'REMESADA' | 'COBRADA' | 'DEVUELTA' | 'ANULADA';

export interface CuotaEntidad {
  id: string;
  entidadId: string;
  entidad: string;
  mes: string;
  importe: number;
  plan: string;
  tramo: number;
  hermanos: number;
  estado: EstadoCuota;
  remesaReferencia: string | null;
  medioCobro: string | null;
  fechaCobro: string | null;
  motivo: string | null;
}

export interface PaginaCuotas {
  elementos: CuotaEntidad[];
  total: number;
  pagina: number;
  tamano: number;
}

export interface CobrosDeLaEntidad {
  mandato: MandatoEntidad | null;
  acreedorNombre: string | null;
  acreedorIdentificador: string | null;
  cuotas: CuotaEntidad[];
}

const COBROS = '/api/plataforma/cobros';
const REMESAS = `${COBROS}/remesas`;
const CUOTAS = `${COBROS}/cuotas`;
const IMPAGOS = '/api/plataforma/impagos';

/** «2027-01» → «enero de 2027». */
export function nombreMes(mes: string): string {
  const [anio, numero] = mes.split('-').map(Number);
  return new Intl.DateTimeFormat('es-ES', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(anio, numero - 1, 1)));
}

/** «2027-01-05» → «05/01/2027». */
export function fechaCorta(fecha: string | null): string {
  if (!fecha) return '';
  const [a, m, d] = fecha.split('-');
  return `${d}/${m}/${a}`;
}

/** Días de gracia hasta solo lectura y cada cuántos días se repite el aviso de impago (S40). */
export interface ConfiguracionImpagos {
  diasGracia: number;
  diasAviso: number;
}

export type EstadoEntidadImpago = 'PRUEBA' | 'ACTIVA' | 'SOLO_LECTURA' | 'SUSPENDIDA';

/** Impago abierto de una entidad (S40): cuotas devueltas sin cobrar. */
export interface ImpagoEntidad {
  id: string;
  entidadId: string;
  entidad: string | null;
  estadoEntidad: EstadoEntidadImpago | null;
  inicio: string;
  dias: number;
  cuotas: number;
  importe: number;
  /** Fecha prevista de solo lectura. */
  limite: string;
  soloLectura: string | null;
  suspendida: string | null;
  avisos: number;
  ultimoAviso: string | null;
}

/** Cobro mensual de Mananta a las entidades (S39; solo SuperAdmin, lo comprueba el backend). */
@Injectable({ providedIn: 'root' })
export class CobrosService {
  private readonly http = inject(HttpClient);

  acreedor(): Promise<AcreedorMananta> {
    return firstValueFrom(this.http.get<AcreedorMananta>(`${COBROS}/acreedor`));
  }

  guardarAcreedor(datos: DatosAcreedor): Promise<AcreedorMananta> {
    return firstValueFrom(this.http.put<AcreedorMananta>(`${COBROS}/acreedor`, datos));
  }

  configuracion(): Promise<ConfiguracionCobros> {
    return firstValueFrom(this.http.get<ConfiguracionCobros>(`${COBROS}/configuracion`));
  }

  mandatos(entidad: string): Promise<MandatosEntidad> {
    return firstValueFrom(this.http.get<MandatosEntidad>(this.rutaMandatos(entidad)));
  }

  crearMandato(entidad: string, datos: DatosMandato): Promise<MandatoEntidad> {
    return firstValueFrom(this.http.post<MandatoEntidad>(this.rutaMandatos(entidad), datos));
  }

  cancelarMandato(entidad: string, mandato: string, motivo: string): Promise<MandatoEntidad> {
    return firstValueFrom(
      this.http.post<MandatoEntidad>(
        `${this.rutaMandatos(entidad)}/${encodeURIComponent(mandato)}/cancelacion`,
        { motivo },
      ),
    );
  }

  vistaPrevia(mes: string, fechaCobro: string): Promise<VistaPreviaCobro> {
    return firstValueFrom(
      this.http.post<VistaPreviaCobro>(`${REMESAS}/vista-previa`, { mes, fechaCobro }),
    );
  }

  generar(
    mes: string,
    fechaCobro: string,
    entidadesExcluidas: string[],
    totalEsperado: number,
  ): Promise<DetalleRemesaCobro> {
    return firstValueFrom(
      this.http.post<DetalleRemesaCobro>(REMESAS, {
        mes,
        fechaCobro,
        entidadesExcluidas,
        totalEsperado,
      }),
    );
  }

  remesas(pagina = 0): Promise<PaginaRemesasCobro> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(this.http.get<PaginaRemesasCobro>(REMESAS, { params }));
  }

  remesa(id: string): Promise<DetalleRemesaCobro> {
    return firstValueFrom(
      this.http.get<DetalleRemesaCobro>(`${REMESAS}/${encodeURIComponent(id)}`),
    );
  }

  async fichero(id: string): Promise<void> {
    const r = await firstValueFrom(
      this.http.get(`${REMESAS}/${encodeURIComponent(id)}/xml`, {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'remesa.xml'));
  }

  cargar(id: string): Promise<DetalleRemesaCobro> {
    return firstValueFrom(
      this.http.post<DetalleRemesaCobro>(`${REMESAS}/${encodeURIComponent(id)}/carga`, {}),
    );
  }

  anular(id: string, motivo: string, confirmado = false): Promise<DetalleRemesaCobro> {
    return firstValueFrom(
      this.http.post<DetalleRemesaCobro>(`${REMESAS}/${encodeURIComponent(id)}/anulacion`, {
        motivo,
        confirmado,
      }),
    );
  }

  devolver(
    id: string,
    adeudo: string,
    motivo: string,
    fecha: string | null,
  ): Promise<DetalleRemesaCobro> {
    return firstValueFrom(
      this.http.post<DetalleRemesaCobro>(
        `${REMESAS}/${encodeURIComponent(id)}/adeudos/${encodeURIComponent(adeudo)}/devolucion`,
        { motivo, fecha },
      ),
    );
  }

  cuotas(entidad: string | null, pagina = 0): Promise<PaginaCuotas> {
    let params = new HttpParams().set('pagina', pagina);
    if (entidad) params = params.set('entidad', entidad);
    return firstValueFrom(this.http.get<PaginaCuotas>(CUOTAS, { params }));
  }

  reintentar(id: string): Promise<CuotaEntidad> {
    return firstValueFrom(
      this.http.post<CuotaEntidad>(`${CUOTAS}/${encodeURIComponent(id)}/reintento`, {}),
    );
  }

  cobrar(id: string, fecha: string): Promise<CuotaEntidad> {
    return firstValueFrom(
      this.http.post<CuotaEntidad>(`${CUOTAS}/${encodeURIComponent(id)}/cobro`, { fecha }),
    );
  }

  anularCuota(id: string, motivo: string): Promise<CuotaEntidad> {
    return firstValueFrom(
      this.http.post<CuotaEntidad>(`${CUOTAS}/${encodeURIComponent(id)}/anulacion`, { motivo }),
    );
  }

  impagos(): Promise<ImpagoEntidad[]> {
    return firstValueFrom(this.http.get<ImpagoEntidad[]>(IMPAGOS));
  }

  configuracionImpagos(): Promise<ConfiguracionImpagos> {
    return firstValueFrom(this.http.get<ConfiguracionImpagos>(`${IMPAGOS}/configuracion`));
  }

  guardarConfiguracionImpagos(datos: ConfiguracionImpagos): Promise<ConfiguracionImpagos> {
    return firstValueFrom(this.http.put<ConfiguracionImpagos>(`${IMPAGOS}/configuracion`, datos));
  }

  suspender(impago: string, motivo: string): Promise<ImpagoEntidad> {
    return firstValueFrom(
      this.http.post<ImpagoEntidad>(`${IMPAGOS}/${encodeURIComponent(impago)}/suspension`, {
        motivo,
      }),
    );
  }

  private rutaMandatos(entidad: string): string {
    return `/api/plataforma/entidades/${encodeURIComponent(entidad)}/mandatos`;
  }
}
