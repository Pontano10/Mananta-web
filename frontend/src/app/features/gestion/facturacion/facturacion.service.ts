import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

const API = '/api/facturacion';

export type TipoFactura = 'F1' | 'F2' | 'R1' | 'R4' | 'R5';
export type EstadoFactura = 'VIGENTE' | 'ANULADA';
export type EnvioFactura = 'PENDIENTE' | 'ACEPTADO' | 'ACEPTADO_CON_ERRORES' | 'RECHAZADO';
export type TratamientoIva = 'IVA_21' | 'IVA_10' | 'IVA_4' | 'EXENTA_ART_20';
export type CausaRectificacion = 'IMPORTE_O_IVA' | 'OTRA';
export const TRATAMIENTOS: readonly TratamientoIva[] = [
  'IVA_21',
  'IVA_10',
  'IVA_4',
  'EXENTA_ART_20',
];
const PORCENTAJE: Record<TratamientoIva, number> = {
  IVA_21: 21,
  IVA_10: 10,
  IVA_4: 4,
  EXENTA_ART_20: 0,
};

export interface FacturaResumen {
  id: string;
  numero: string;
  tipo: TipoFactura;
  fecha: string;
  destinatario: string | null;
  total: number;
  estado: EstadoFactura;
  envio: EnvioFactura;
}

export interface PaginaFacturas {
  elementos: FacturaResumen[];
  pagina: number;
  tamano: number;
  total: number;
  importeVigente: number;
}

export interface ReferenciaFactura {
  id: string;
  numero: string;
}

export interface RegistroFactura {
  anulacion: boolean;
  momento: string;
  estado: EnvioFactura;
  codigoError: string | null;
  error: string | null;
  csv: string | null;
}

/** Factura emitida (S43). Con solo VER, el NIF llega enmascarado y sin domicilio. */
export interface FacturaDetalle {
  id: string;
  numero: string;
  tipo: TipoFactura;
  fecha: string;
  fechaOperacion: string | null;
  destinatario: { nombre: string; nif: string; domicilio: string | null } | null;
  lineas: { descripcion: string; base: number; tratamiento: TratamientoIva }[];
  desglose: { tratamiento: TratamientoIva; base: number; cuota: number }[];
  base: number;
  cuota: number;
  total: number;
  rectifica: ReferenciaFactura | null;
  motivoRectificacion: string | null;
  rectificativas: ReferenciaFactura[];
  estado: EstadoFactura;
  motivoAnulacion: string | null;
  anulada: string | null;
  envio: EnvioFactura;
  registros: RegistroFactura[];
  sePuedeRectificar: boolean;
  sePuedeAnular: boolean;
  sePuedeReenviar: boolean;
}

/** Estado del envío a Hacienda. */
export interface EstadoFacturacion {
  pruebas: boolean;
  datosCompletos: boolean;
  pendientes: number;
  rechazados: number;
  ultimoEnvio: string | null;
  incidencia: string | null;
}

export interface DeclaracionResponsable {
  sistema: string;
  idSistema: string;
  version: string;
  productor: string;
  nif: string;
  direccion: string;
  fecha: string;
  lugar: string;
}

export interface DatosLinea {
  descripcion: string;
  base: string;
  tratamiento: TratamientoIva;
}

export interface DatosFactura {
  /** Una por formulario: repetir el envío no emite otra factura. */
  clave: string;
  destinatario: { nombre: string; nif: string; domicilio: string } | null;
  fechaOperacion: string | null;
  lineas: DatosLinea[];
}

export interface DatosRectificacion {
  clave: string;
  causa: CausaRectificacion;
  motivo: string;
  lineas: DatosLinea[];
}

/** Total con IVA, calculado como en el servidor: una cuota por tipo sobre la suma de sus bases. */
export function totalConIva(lineas: { base: number; tratamiento: TratamientoIva }[]): number {
  const bases = new Map<TratamientoIva, number>();
  for (const l of lineas) {
    bases.set(l.tratamiento, (bases.get(l.tratamiento) ?? 0) + Math.round(l.base * 100));
  }
  let centimos = 0;
  bases.forEach((base, t) => (centimos += base + Math.round((base * PORCENTAJE[t]) / 100)));
  return centimos / 100;
}

/** API de Facturación (S43). */
@Injectable({ providedIn: 'root' })
export class FacturacionService {
  private readonly http = inject(HttpClient);

  estado(): Promise<EstadoFacturacion> {
    return firstValueFrom(this.http.get<EstadoFacturacion>(`${API}/estado`));
  }

  declaracion(): Promise<DeclaracionResponsable> {
    return firstValueFrom(this.http.get<DeclaracionResponsable>(`${API}/declaracion-responsable`));
  }

  facturas(anio: number, pagina: number): Promise<PaginaFacturas> {
    const params = new HttpParams().set('anio', anio).set('pagina', pagina);
    return firstValueFrom(this.http.get<PaginaFacturas>(`${API}/facturas`, { params }));
  }

  factura(id: string): Promise<FacturaDetalle> {
    return firstValueFrom(this.http.get<FacturaDetalle>(`${API}/facturas/${id}`));
  }

  emitir(datos: DatosFactura): Promise<FacturaDetalle> {
    return firstValueFrom(this.http.post<FacturaDetalle>(`${API}/facturas`, datos));
  }

  rectificar(id: string, datos: DatosRectificacion): Promise<FacturaDetalle> {
    return firstValueFrom(
      this.http.post<FacturaDetalle>(`${API}/facturas/${id}/rectificar`, datos),
    );
  }

  anular(id: string, motivo: string): Promise<FacturaDetalle> {
    return firstValueFrom(
      this.http.post<FacturaDetalle>(`${API}/facturas/${id}/anular`, { motivo }),
    );
  }

  reenviar(id: string): Promise<FacturaDetalle> {
    return firstValueFrom(this.http.post<FacturaDetalle>(`${API}/facturas/${id}/reenviar`, null));
  }

  async descargarPdf(id: string, numero: string): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get(`${API}/facturas/${id}/pdf`, { observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, `${numero}.pdf`));
  }
}
