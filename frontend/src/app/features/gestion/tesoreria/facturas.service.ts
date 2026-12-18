import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

export type EstadoFactura = 'PENDIENTE' | 'PAGADA' | 'ANULADA';
export const ESTADOS_FACTURA: readonly EstadoFactura[] = ['PENDIENTE', 'PAGADA', 'ANULADA'];
/** Filtro de plazo de la lista: vencidas, que vencen pronto o ambas (enlace del correo de aviso). */
export type PlazoFactura = 'vencidas' | 'proximas' | 'ambas';

export interface Proveedor {
  id: string;
  nombre: string;
  nif: string | null;
  correo: string | null;
  telefono: string | null;
  ibanEnmascarado: string | null;
  categoriaId: string | null;
  categoria: string | null;
  nota: string | null;
  archivado: boolean;
  pendientes: number;
  importePendiente: number;
  version: number;
}

export interface DatosProveedor {
  nombre: string;
  nif: string | null;
  correo: string | null;
  telefono: string | null;
  iban?: string | null;
  quitarIban?: boolean;
  categoriaId: string | null;
  nota: string | null;
  version?: number;
}

export interface PaginaProveedores {
  elementos: Proveedor[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface Factura {
  id: string;
  proveedorId: string;
  proveedor: string;
  numero: string;
  fechaEmision: string;
  fechaVencimiento: string;
  concepto: string;
  categoriaId: string;
  categoria: string;
  importe: number;
  estado: EstadoFactura;
  vencida: boolean;
  vencePronto: boolean;
  conFichero: boolean;
  version: number;
}

export interface PagoFactura {
  id: string;
  fecha: string;
  cuentaId: string;
  cuenta: string;
  importe: number;
  nota: string | null;
  vigente: boolean;
  motivo: string | null;
  deshecho: string | null;
  movimientoId: string | null;
}

export interface FacturaDetalle {
  factura: Factura;
  nota: string | null;
  ficheroNombre: string | null;
  ficheroTipo: string | null;
  ficheroTamano: number | null;
  motivoAnulacion: string | null;
  anulada: string | null;
  pagos: PagoFactura[];
}

export interface DatosFactura {
  proveedorId: string;
  numero: string;
  fechaEmision: string;
  fechaVencimiento: string | null;
  concepto: string;
  categoriaId: string | null;
  importe: number;
  nota: string | null;
  version?: number;
}

export interface PaginaFacturas {
  elementos: Factura[];
  pagina: number;
  tamano: number;
  total: number;
  importe: number;
  pendiente: number;
  vencido: number;
}

export interface FiltroFacturas {
  estado?: EstadoFactura;
  proveedor?: string;
  plazo?: PlazoFactura;
  q?: string;
}

export interface ResumenVencimientos {
  vencidas: number;
  importeVencido: number;
  proximas: number;
  importeProximo: number;
  dias: number;
}

const API = '/api/tesoreria';
const ruta = (id: string) => `${API}/facturas/${encodeURIComponent(id)}`;

/** Parámetros de la lista de facturas a partir del filtro de la pantalla. */
export function parametrosFacturas(filtro: FiltroFacturas, pagina: number): HttpParams {
  let params = new HttpParams().set('pagina', pagina);
  if (filtro.estado) params = params.set('estado', filtro.estado);
  if (filtro.proveedor) params = params.set('proveedor', filtro.proveedor);
  if (filtro.plazo === 'vencidas' || filtro.plazo === 'ambas')
    params = params.set('vencidas', true);
  if (filtro.plazo === 'proximas' || filtro.plazo === 'ambas')
    params = params.set('proximas', true);
  if (filtro.q) params = params.set('q', filtro.q);
  return params;
}

/** Proveedores y facturas recibidas (S34). */
@Injectable({ providedIn: 'root' })
export class FacturasService {
  private readonly http = inject(HttpClient);

  proveedores(q: string, archivados: boolean, pagina = 0): Promise<PaginaProveedores> {
    const params = new HttpParams().set('pagina', pagina).set('archivados', archivados).set('q', q);
    return firstValueFrom(this.http.get<PaginaProveedores>(`${API}/proveedores`, { params }));
  }

  crearProveedor(datos: DatosProveedor): Promise<Proveedor> {
    return firstValueFrom(this.http.post<Proveedor>(`${API}/proveedores`, datos));
  }

  modificarProveedor(id: string, datos: DatosProveedor): Promise<Proveedor> {
    return firstValueFrom(
      this.http.put<Proveedor>(`${API}/proveedores/${encodeURIComponent(id)}`, datos),
    );
  }

  archivarProveedor(id: string, archivada: boolean): Promise<Proveedor> {
    return firstValueFrom(
      this.http.post<Proveedor>(`${API}/proveedores/${encodeURIComponent(id)}/archivo`, {
        archivada,
      }),
    );
  }

  facturas(filtro: FiltroFacturas, pagina: number): Promise<PaginaFacturas> {
    return firstValueFrom(
      this.http.get<PaginaFacturas>(`${API}/facturas`, {
        params: parametrosFacturas(filtro, pagina),
      }),
    );
  }

  factura(id: string): Promise<FacturaDetalle> {
    return firstValueFrom(this.http.get<FacturaDetalle>(ruta(id)));
  }

  crear(datos: DatosFactura, fichero: File | null): Promise<FacturaDetalle> {
    const formulario = new FormData();
    formulario.append('datos', new Blob([JSON.stringify(datos)], { type: 'application/json' }));
    if (fichero) formulario.append('fichero', fichero, fichero.name);
    return firstValueFrom(this.http.post<FacturaDetalle>(`${API}/facturas`, formulario));
  }

  modificar(id: string, datos: DatosFactura): Promise<FacturaDetalle> {
    return firstValueFrom(this.http.put<FacturaDetalle>(ruta(id), datos));
  }

  cambiarFichero(id: string, fichero: File): Promise<FacturaDetalle> {
    const formulario = new FormData();
    formulario.append('fichero', fichero, fichero.name);
    return firstValueFrom(this.http.put<FacturaDetalle>(`${ruta(id)}/fichero`, formulario));
  }

  async descargar(id: string): Promise<void> {
    const r = await firstValueFrom(
      this.http.get(`${ruta(id)}/fichero`, { observe: 'response', responseType: 'blob' }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'factura.pdf'));
  }

  anular(f: Factura, motivo: string): Promise<FacturaDetalle> {
    return firstValueFrom(
      this.http.post<FacturaDetalle>(`${ruta(f.id)}/anulacion`, { motivo, version: f.version }),
    );
  }

  pagar(
    f: Factura,
    fecha: string,
    cuentaId: string | null,
    nota: string | null,
  ): Promise<FacturaDetalle> {
    return firstValueFrom(
      this.http.post<FacturaDetalle>(`${ruta(f.id)}/pago`, {
        fecha,
        cuentaId,
        nota,
        version: f.version,
      }),
    );
  }

  deshacerPago(f: Factura, motivo: string): Promise<FacturaDetalle> {
    return firstValueFrom(
      this.http.post<FacturaDetalle>(`${ruta(f.id)}/pago/deshacer`, {
        motivo,
        version: f.version,
      }),
    );
  }

  resumen(): Promise<ResumenVencimientos> {
    return firstValueFrom(
      this.http.get<ResumenVencimientos>(`${API}/facturas/resumen-vencimientos`),
    );
  }

  diasAviso(): Promise<number> {
    return firstValueFrom(
      this.http.get<{ avisoDias: number }>(`${API}/facturas/configuracion`),
    ).then((c) => c.avisoDias);
  }

  cambiarDiasAviso(avisoDias: number): Promise<number> {
    return firstValueFrom(
      this.http.put<{ avisoDias: number }>(`${API}/facturas/configuracion`, { avisoDias }),
    ).then((c) => c.avisoDias);
  }
}
