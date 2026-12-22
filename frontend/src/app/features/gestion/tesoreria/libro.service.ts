import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type TipoMovimiento = 'INGRESO' | 'GASTO' | 'TRASPASO';
export const TIPOS_MOVIMIENTO: readonly TipoMovimiento[] = ['INGRESO', 'GASTO', 'TRASPASO'];
export type OrigenMovimiento =
  'MANUAL' | 'COBRO' | 'REMESA' | 'RECTIFICACION' | 'FACTURA' | 'DONATIVO';
export type TipoCuenta = 'CAJA' | 'BANCO';
export const TIPOS_CUENTA: readonly TipoCuenta[] = ['CAJA', 'BANCO'];
export type UsoCuenta = 'EFECTIVO' | 'BANCO';

export interface CuentaTesoreria {
  id: string;
  tipo: TipoCuenta;
  nombre: string;
  ibanEnmascarado: string | null;
  uso: UsoCuenta | null;
  codigoPgc: string | null;
  saldoApertura: number;
  ejercicioApertura: number;
  ejercicioAperturaEtiqueta: string;
  aperturaEditable: boolean;
  archivada: boolean;
  saldo: number;
  version: number;
}

export interface DatosCuenta {
  tipo: TipoCuenta;
  nombre: string;
  iban?: string;
  quitarIban?: boolean;
  uso: UsoCuenta | null;
  codigoPgc?: string;
  saldoApertura?: number;
  ejercicioApertura?: number;
  version?: number;
}

export interface CategoriaMovimiento {
  id: string;
  tipo: 'INGRESO' | 'GASTO';
  nombre: string;
  codigoPgc: string | null;
  sistema: boolean;
  archivada: boolean;
  version: number;
}

export interface Movimiento {
  id: string;
  ejercicio: number;
  fecha: string;
  tipo: TipoMovimiento;
  cuentaId: string;
  cuenta: string;
  cuentaDestinoId: string | null;
  cuentaDestino: string | null;
  categoriaId: string | null;
  categoria: string | null;
  importe: number;
  concepto: string;
  nota: string | null;
  origen: OrigenMovimiento;
  reciboId: string | null;
  remesaId: string | null;
  facturaId: string | null;
  editable: boolean;
  version: number;
}

export interface DatosMovimiento {
  tipo: TipoMovimiento;
  fecha: string;
  cuentaId: string;
  cuentaDestinoId: string | null;
  categoriaId: string | null;
  importe: number;
  concepto: string;
  nota: string | null;
  version?: number;
}

export interface PaginaMovimientos {
  elementos: Movimiento[];
  pagina: number;
  tamano: number;
  total: number;
  ingresos: number;
  gastos: number;
  resultado: number;
}

export interface FiltroLibro {
  ejercicio?: number;
  cuenta?: string;
  tipo?: TipoMovimiento;
  categoria?: string;
  origen?: 'MANUAL' | 'AUTOMATICO';
  desde?: string;
  hasta?: string;
  q?: string;
}

export interface SaldoCuenta {
  cuentaId: string;
  nombre: string;
  tipo: TipoCuenta;
  archivada: boolean;
  inicial: number;
  entradas: number;
  salidas: number;
  saldoFinal: number;
}

export interface Ejercicio {
  ejercicio: number;
  etiqueta: string;
  inicio: string;
  fin: string;
  estado: 'ABIERTO' | 'CERRADO';
  cerrado: string | null;
  ingresos: number;
  gastos: number;
  resultado: number;
  saldos: SaldoCuenta[];
  cerrable: boolean;
  confirmacion: string;
}

const API = '/api/tesoreria';

/** Libro de ingresos y gastos (S33): cuentas, categorías, movimientos y ejercicios. */
@Injectable({ providedIn: 'root' })
export class LibroService {
  private readonly http = inject(HttpClient);

  cuentas(): Promise<CuentaTesoreria[]> {
    return firstValueFrom(this.http.get<CuentaTesoreria[]>(`${API}/cuentas`));
  }

  crearCuenta(datos: DatosCuenta): Promise<CuentaTesoreria> {
    return firstValueFrom(this.http.post<CuentaTesoreria>(`${API}/cuentas`, datos));
  }

  modificarCuenta(id: string, datos: DatosCuenta): Promise<CuentaTesoreria> {
    return firstValueFrom(
      this.http.put<CuentaTesoreria>(`${API}/cuentas/${encodeURIComponent(id)}`, datos),
    );
  }

  archivarCuenta(id: string, archivada: boolean): Promise<CuentaTesoreria> {
    return firstValueFrom(
      this.http.post<CuentaTesoreria>(`${API}/cuentas/${encodeURIComponent(id)}/archivo`, {
        archivada,
      }),
    );
  }

  categorias(): Promise<CategoriaMovimiento[]> {
    return firstValueFrom(this.http.get<CategoriaMovimiento[]>(`${API}/categorias-movimiento`));
  }

  crearCategoria(
    tipo: 'INGRESO' | 'GASTO',
    nombre: string,
    codigoPgc: string | null,
  ): Promise<CategoriaMovimiento> {
    return firstValueFrom(
      this.http.post<CategoriaMovimiento>(`${API}/categorias-movimiento`, {
        tipo,
        nombre,
        codigoPgc,
      }),
    );
  }

  modificarCategoria(
    c: CategoriaMovimiento,
    nombre: string,
    codigoPgc: string | null,
  ): Promise<CategoriaMovimiento> {
    return firstValueFrom(
      this.http.put<CategoriaMovimiento>(
        `${API}/categorias-movimiento/${encodeURIComponent(c.id)}`,
        { nombre, codigoPgc, version: c.version },
      ),
    );
  }

  archivarCategoria(id: string, archivada: boolean): Promise<CategoriaMovimiento> {
    return firstValueFrom(
      this.http.post<CategoriaMovimiento>(
        `${API}/categorias-movimiento/${encodeURIComponent(id)}/archivo`,
        { archivada },
      ),
    );
  }

  movimientos(filtro: FiltroLibro, pagina: number): Promise<PaginaMovimientos> {
    let params = new HttpParams().set('pagina', pagina);
    for (const [clave, valor] of Object.entries(filtro)) {
      if (valor !== undefined && valor !== null && valor !== '') {
        params = params.set(clave, String(valor));
      }
    }
    return firstValueFrom(this.http.get<PaginaMovimientos>(`${API}/movimientos`, { params }));
  }

  crearMovimiento(datos: DatosMovimiento): Promise<Movimiento> {
    return firstValueFrom(this.http.post<Movimiento>(`${API}/movimientos`, datos));
  }

  modificarMovimiento(id: string, datos: DatosMovimiento): Promise<Movimiento> {
    return firstValueFrom(
      this.http.put<Movimiento>(`${API}/movimientos/${encodeURIComponent(id)}`, datos),
    );
  }

  borrarMovimiento(m: Movimiento): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(`${API}/movimientos/${encodeURIComponent(m.id)}`, {
        params: new HttpParams().set('version', m.version),
      }),
    );
  }

  ejercicios(): Promise<Ejercicio[]> {
    return firstValueFrom(this.http.get<Ejercicio[]>(`${API}/ejercicios`));
  }

  ejercicio(n: number): Promise<Ejercicio> {
    return firstValueFrom(this.http.get<Ejercicio>(`${API}/ejercicios/${n}`));
  }

  cerrar(n: number, confirmacion: string): Promise<Ejercicio> {
    return firstValueFrom(
      this.http.post<Ejercicio>(`${API}/ejercicios/${n}/cierre`, { confirmacion }),
    );
  }
}
