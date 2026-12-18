import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';
import { FiltroLibro } from './libro.service';

const API = '/api/tesoreria';

export type FormatoInforme = 'excel' | 'pdf';
export type InformeDescargable = 'resultados' | 'estado' | 'comparativa';

export interface LineaResultado {
  categoriaId: string;
  nombre: string;
  codigoPgc: string | null;
  archivada: boolean;
  importe: number;
  porcentaje: number | null;
  anterior: number | null;
  diferencia: number | null;
  variacion: number | null;
}

export interface MesResultado {
  anio: number;
  mes: number;
  desde: string;
  hasta: string;
  ingresos: number;
  gastos: number;
  resultado: number;
  acumulado: number;
}

export interface InformeResultados {
  ejercicio: number;
  etiqueta: string;
  inicio: string;
  fin: string;
  provisional: boolean;
  anterior: number | null;
  etiquetaAnterior: string | null;
  cuentaId: string | null;
  cuentaNombre: string | null;
  ingresos: LineaResultado[];
  gastos: LineaResultado[];
  totalIngresos: number;
  totalGastos: number;
  resultado: number;
  ingresosAnterior: number | null;
  gastosAnterior: number | null;
  resultadoAnterior: number | null;
  meses: MesResultado[];
}

export interface SaldoInforme {
  cuentaId: string | null;
  nombre: string | null;
  tipo: 'CAJA' | 'BANCO' | null;
  archivada: boolean;
  inicial: number;
  ingresos: number;
  gastos: number;
  traspasosEntrada: number;
  traspasosSalida: number;
  saldoFinal: number;
}

export interface EstadoTesoreria {
  ejercicio: number;
  etiqueta: string;
  inicio: string;
  fin: string;
  provisional: boolean;
  cuentas: SaldoInforme[];
  total: SaldoInforme;
  recibosPendientes: number;
  pendienteCobro: number;
  devuelto: number;
  vencidoCobro: number;
  facturasPendientes: number;
  pendientePago: number;
  vencidoPago: number;
  posicionNeta: number;
  fecha: string;
}

export interface ColumnaComparativa {
  ejercicio: number;
  etiqueta: string;
  provisional: boolean;
  ingresos: number;
  gastos: number;
  resultado: number;
  saldoFinal: number;
  hermanosConRecibos: number;
}

export interface FilaComparativa {
  categoriaId: string;
  nombre: string;
  codigoPgc: string | null;
  importes: number[];
}

export interface Comparativa {
  ejercicios: ColumnaComparativa[];
  ingresos: FilaComparativa[];
  gastos: FilaComparativa[];
}

/** Parámetros de cada informe; los vacíos no se envían. */
export type ParametrosInforme = Record<string, string | number | boolean | null | undefined>;

function parametros(valores: ParametrosInforme): HttpParams {
  let params = new HttpParams();
  for (const [clave, valor] of Object.entries(valores)) {
    if (valor !== undefined && valor !== null && valor !== '' && valor !== false) {
      params = params.set(clave, String(valor));
    }
  }
  return params;
}

/** Porcentaje con un decimal al estilo español («12,5 %»); vacío si no hay. */
export function porcentaje(valor: number | null | undefined): string {
  if (valor === null || valor === undefined) return '';
  return (
    new Intl.NumberFormat('es-ES', { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(
      valor,
    ) + ' %'
  );
}

/** Informes de tesorería (S35): consultas y descargas en Excel o PDF. */
@Injectable({ providedIn: 'root' })
export class InformesService {
  private readonly http = inject(HttpClient);

  resultados(ejercicio?: number, cuenta?: string): Promise<InformeResultados> {
    return firstValueFrom(
      this.http.get<InformeResultados>(`${API}/informes/resultados`, {
        params: parametros({ ejercicio, cuenta }),
      }),
    );
  }

  estado(ejercicio?: number): Promise<EstadoTesoreria> {
    return firstValueFrom(
      this.http.get<EstadoTesoreria>(`${API}/informes/estado`, {
        params: parametros({ ejercicio }),
      }),
    );
  }

  comparativa(desde?: number, hasta?: number): Promise<Comparativa> {
    return firstValueFrom(
      this.http.get<Comparativa>(`${API}/informes/comparativa`, {
        params: parametros({ desde, hasta }),
      }),
    );
  }

  descargar(
    informe: InformeDescargable,
    formato: FormatoInforme,
    valores: ParametrosInforme,
  ): Promise<void> {
    return this.bajar(
      `${API}/informes/${informe}/${formato}`,
      valores,
      `${informe}.${formato === 'pdf' ? 'pdf' : 'xlsx'}`,
    );
  }

  morosidadPdf(hasta: string): Promise<void> {
    return this.bajar(`${API}/morosidad/pdf`, { hasta }, 'morosidad.pdf');
  }

  libroExcel(filtro: FiltroLibro): Promise<void> {
    return this.bajar(`${API}/movimientos/excel`, { ...filtro }, 'libro.xlsx');
  }

  private async bajar(url: string, valores: ParametrosInforme, defecto: string): Promise<void> {
    const r = await firstValueFrom(
      this.http.get(url, {
        params: parametros(valores),
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, defecto));
  }
}
