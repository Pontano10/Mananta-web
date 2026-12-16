import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type Fraccionamiento = 'ANUAL' | 'SEMESTRAL' | 'TRIMESTRAL' | 'MENSUAL';
export const FRACCIONAMIENTOS: readonly Fraccionamiento[] = [
  'ANUAL',
  'SEMESTRAL',
  'TRIMESTRAL',
  'MENSUAL',
];
export const PLAZOS: Record<Fraccionamiento, number> = {
  ANUAL: 1,
  SEMESTRAL: 2,
  TRIMESTRAL: 4,
  MENSUAL: 12,
};

export interface ImporteCategoria {
  categoriaId: string;
  nombre: string;
  activa: boolean;
  importeAnual: number | null;
}

export interface CuotasVista {
  ejercicio: number;
  etiqueta: string;
  ejercicioActual: number;
  inicio: string;
  fin: string;
  fraccionamiento: Fraccionamiento;
  prorrateoAltas: boolean;
  conRecibos: boolean;
  importes: ImporteCategoria[];
}

export interface ResumenGeneracion {
  ejercicio: number;
  hastaMes: number;
  recibos: number;
  total: number;
  yaExistian: number;
  noPagan: number;
  categoriasSinImporte: string[];
}

export interface Recibo {
  id: string;
  ejercicio: number;
  numero: string;
  hermanoId: string;
  hermanoNumero: number | null;
  hermanoNombre: string | null;
  pagadorId: string;
  pagadorNombre: string | null;
  concepto: string;
  importe: number;
  prorrateado: boolean;
  formaPago: 'DOMICILIACION' | 'VENTANILLA';
  estado: 'PENDIENTE';
  fechaInicio: string;
  fechaFin: string;
  tipo: 'ORDINARIA' | 'EXTRAORDINARIA';
}

export interface PaginaRecibos {
  elementos: Recibo[];
  pagina: number;
  tamano: number;
  total: number;
  totalImporte: number;
}

export interface CuotaHermano {
  hermanoId: string;
  categoria: string;
  ejercicio: number;
  etiquetaEjercicio: string;
  importeAnual: number | null;
  fraccionamientoEntidad: Fraccionamiento;
  fraccionamientoPropio: Fraccionamiento | null;
  fraccionamientoAplicado: Fraccionamiento;
  bloqueado: boolean;
  recibos: Recibo[];
}

export type AlcanceCuotaExtra = 'TODOS' | 'CATEGORIAS' | 'HERMANOS';
export const ALCANCES: readonly AlcanceCuotaExtra[] = ['TODOS', 'CATEGORIAS', 'HERMANOS'];
export type EstadoCuotaExtra = 'BORRADOR' | 'EMITIDA';

export interface ResumenCuotaExtra {
  id: string;
  concepto: string;
  importe: number;
  fechaCargo: string;
  plazos: number;
  alcance: AlcanceCuotaExtra;
  estado: EstadoCuotaExtra;
  hermanos: number;
  recibos: number;
  total: number;
}

export interface PaginaCuotasExtra {
  elementos: ResumenCuotaExtra[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface HermanoCuotaExtra {
  id: string;
  numero: number;
  nombre: string;
}

export interface VistaCuotaExtra {
  cuota: ResumenCuotaExtra;
  descripcion: string | null;
  categorias: string[];
  hermanos: HermanoCuotaExtra[];
  version: number;
}

export interface DatosCuotaExtra {
  concepto: string;
  descripcion: string | null;
  importe: number;
  fechaCargo: string;
  plazos: number;
  alcance: AlcanceCuotaExtra;
  categorias: string[];
  hermanos: string[];
  version: number | null;
}

export interface ResumenEmision {
  hermanos: number;
  recibos: number;
  total: number;
  yaExistian: number;
}

const API = '/api/tesoreria';

const FORMATO_EUROS = new Intl.NumberFormat('es-ES', { style: 'currency', currency: 'EUR' });

/** Un importe en euros con formato español: 1.234,50 €. */
export function euros(valor: number | null | undefined): string {
  return valor === null || valor === undefined ? '—' : FORMATO_EUROS.format(valor);
}

/** Convierte lo escrito («12,5», «1.234,50») en número, o `null` si no es un importe válido de 0 a 9.999,99. */
export function leerImporte(texto: string): number | null {
  const limpio = texto.trim().replace(/\s/g, '').replace(/\./g, '').replace(',', '.');
  if (!/^\d{1,4}(\.\d{1,2})?$/.test(limpio)) return null;
  const valor = Number(limpio);
  return valor >= 0 && valor <= 9999.99 ? valor : null;
}

/** Importe de cada plazo como se reparte en el servidor: céntimos sobrantes en el último. */
export function repartoPlazos(
  anual: number,
  f: Fraccionamiento,
): { normal: number; ultimo: number } {
  return repartoEnPlazos(anual, PLAZOS[f]);
}

/** Reparto de un importe en `n` plazos iguales a céntimos; lo que sobre va en el último (S28). */
export function repartoEnPlazos(total: number, n: number): { normal: number; ultimo: number } {
  const centimos = Math.round(total * 100);
  const base = Math.floor(centimos / n);
  return { normal: base / 100, ultimo: (centimos - base * (n - 1)) / 100 };
}

/** Una fecha ISO (AAAA-MM-DD) como «15/06/2030». */
export function fechaCorta(iso: string): string {
  const [anio, mes, dia] = iso.split('-');
  return `${dia}/${mes}/${anio}`;
}

/** Cuotas ordinarias y recibos (S27). */
@Injectable({ providedIn: 'root' })
export class TesoreriaService {
  private readonly http = inject(HttpClient);

  cuotas(ejercicio?: number): Promise<CuotasVista> {
    let params = new HttpParams();
    if (ejercicio !== undefined) params = params.set('ejercicio', ejercicio);
    return firstValueFrom(this.http.get<CuotasVista>(`${API}/cuotas`, { params }));
  }

  configurar(fraccionamiento: Fraccionamiento, prorrateoAltas: boolean): Promise<CuotasVista> {
    return firstValueFrom(
      this.http.put<CuotasVista>(`${API}/cuotas`, { fraccionamiento, prorrateoAltas }),
    );
  }

  guardarImportes(
    ejercicio: number,
    importes: { categoriaId: string; importe: number }[],
  ): Promise<CuotasVista> {
    return firstValueFrom(
      this.http.put<CuotasVista>(`${API}/cuotas/${ejercicio}/importes`, { importes }),
    );
  }

  copiarDelAnterior(ejercicio: number): Promise<CuotasVista> {
    return firstValueFrom(
      this.http.post<CuotasVista>(`${API}/cuotas/${ejercicio}/importes/copiar-anterior`, null),
    );
  }

  vistaPrevia(ejercicio: number, hastaMes: number): Promise<ResumenGeneracion> {
    const params = new HttpParams().set('ejercicio', ejercicio).set('hastaMes', hastaMes);
    return firstValueFrom(
      this.http.get<ResumenGeneracion>(`${API}/recibos/generacion`, { params }),
    );
  }

  generar(ejercicio: number, hastaMes: number): Promise<ResumenGeneracion> {
    return firstValueFrom(
      this.http.post<ResumenGeneracion>(`${API}/recibos/generacion`, { ejercicio, hastaMes }),
    );
  }

  deshacerUltima(): Promise<ResumenGeneracion> {
    return firstValueFrom(this.http.delete<ResumenGeneracion>(`${API}/recibos/generacion/ultima`));
  }

  recibos(
    ejercicio: number | undefined,
    mes: number | undefined,
    texto: string,
    pagina: number,
    tipo?: string,
    extraordinaria?: string,
  ): Promise<PaginaRecibos> {
    let params = new HttpParams().set('pagina', pagina);
    if (ejercicio !== undefined) params = params.set('ejercicio', ejercicio);
    if (tipo) params = params.set('tipo', tipo);
    if (extraordinaria) params = params.set('extraordinaria', extraordinaria);
    if (mes !== undefined) params = params.set('mes', mes);
    if (texto.trim()) params = params.set('texto', texto.trim());
    return firstValueFrom(this.http.get<PaginaRecibos>(`${API}/recibos`, { params }));
  }

  deHermano(id: string): Promise<CuotaHermano> {
    return firstValueFrom(
      this.http.get<CuotaHermano>(`${API}/hermanos/${encodeURIComponent(id)}/cuota`),
    );
  }

  cambiarFraccionamiento(
    id: string,
    fraccionamiento: Fraccionamiento | null,
  ): Promise<CuotaHermano> {
    return firstValueFrom(
      this.http.put<CuotaHermano>(`${API}/hermanos/${encodeURIComponent(id)}/fraccionamiento`, {
        fraccionamiento,
      }),
    );
  }

  // --- Cuotas extraordinarias (S28) ---

  extraordinarias(pagina: number): Promise<PaginaCuotasExtra> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(this.http.get<PaginaCuotasExtra>(`${API}/extraordinarias`, { params }));
  }

  extraordinaria(id: string): Promise<VistaCuotaExtra> {
    return firstValueFrom(
      this.http.get<VistaCuotaExtra>(`${API}/extraordinarias/${encodeURIComponent(id)}`),
    );
  }

  crearExtraordinaria(datos: DatosCuotaExtra): Promise<VistaCuotaExtra> {
    return firstValueFrom(this.http.post<VistaCuotaExtra>(`${API}/extraordinarias`, datos));
  }

  editarExtraordinaria(id: string, datos: DatosCuotaExtra): Promise<VistaCuotaExtra> {
    return firstValueFrom(
      this.http.put<VistaCuotaExtra>(`${API}/extraordinarias/${encodeURIComponent(id)}`, datos),
    );
  }

  borrarExtraordinaria(id: string): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(`${API}/extraordinarias/${encodeURIComponent(id)}`),
    );
  }

  vistaPreviaEmision(id: string): Promise<ResumenEmision> {
    return firstValueFrom(
      this.http.get<ResumenEmision>(
        `${API}/extraordinarias/${encodeURIComponent(id)}/vista-previa`,
      ),
    );
  }

  emitirExtraordinaria(id: string): Promise<ResumenEmision> {
    return firstValueFrom(
      this.http.post<ResumenEmision>(
        `${API}/extraordinarias/${encodeURIComponent(id)}/emision`,
        null,
      ),
    );
  }

  retirarExtraordinaria(id: string): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(`${API}/extraordinarias/${encodeURIComponent(id)}/emision`),
    );
  }

  anadirHermanos(id: string, hermanos: string[]): Promise<ResumenEmision> {
    return firstValueFrom(
      this.http.post<ResumenEmision>(`${API}/extraordinarias/${encodeURIComponent(id)}/hermanos`, {
        hermanos,
      }),
    );
  }

  quitarHermano(id: string, hermanoId: string): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(
        `${API}/extraordinarias/${encodeURIComponent(id)}/hermanos/${encodeURIComponent(hermanoId)}`,
      ),
    );
  }

  buscarHermanos(texto: string): Promise<HermanoCuotaExtra[]> {
    const params = new HttpParams().set('texto', texto);
    return firstValueFrom(
      this.http.get<HermanoCuotaExtra[]>(`${API}/extraordinarias/buscar-hermanos`, { params }),
    );
  }
}
