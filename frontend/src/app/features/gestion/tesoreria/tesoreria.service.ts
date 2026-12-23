import { HttpClient, HttpParams } from '@angular/common/http';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';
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
/** Meses entre un plazo y el siguiente. */
export const MESES_PLAZO: Record<Fraccionamiento, number> = {
  ANUAL: 12,
  SEMESTRAL: 6,
  TRIMESTRAL: 3,
  MENSUAL: 1,
};

/** Cuota de ingreso de la entidad y duración máxima (en meses) de los pagos a plazos (S50). */
export interface CuotaIngreso {
  activa: boolean;
  concepto: string;
  importe: number | null;
  frecuencia: Fraccionamiento;
  plazos: number;
  duracionMaxima: number;
}

export interface DatosCobroIngreso {
  concepto: string;
  importe: number;
  frecuencia: Fraccionamiento;
  plazos: number;
  primerCobro: string;
  formaPago: 'DOMICILIACION' | 'VENTANILLA';
  /** Cuotas de ingreso que ya tenía al decidir cobrarla: evita cobrarla dos veces. */
  previas: number;
}

export interface IngresoHermano {
  fechaPropuesta: string;
  conMandato: boolean;
  deBaja: boolean;
  cobradas: ResumenCuotaExtra[];
  configuracion: CuotaIngreso;
}

export interface AltaSinIngreso {
  id: string;
  numero: number;
  nombre: string;
  fechaAlta: string;
}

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
  ingreso: CuotaIngreso;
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
  estado: EstadoRecibo;
  fechaInicio: string;
  fechaFin: string;
  tipo: TipoRecibo;
  importeCobrado: number;
  pendiente: number;
  version: number;
  /** Código del banco de la última devolución, si el recibo está devuelto (S31). */
  motivoDevolucion?: string | null;
}

export type TipoRecibo = 'ORDINARIA' | 'EXTRAORDINARIA' | 'GASTOS_DEVOLUCION' | 'RESERVA';
export const TIPOS_RECIBO: readonly TipoRecibo[] = [
  'ORDINARIA',
  'EXTRAORDINARIA',
  'GASTOS_DEVOLUCION',
  'RESERVA',
];

export type EstadoRecibo =
  'PENDIENTE' | 'PARCIAL' | 'COBRADO' | 'ANULADO' | 'REMESADO' | 'DEVUELTO';
export const ESTADOS_RECIBO: readonly EstadoRecibo[] = [
  'PENDIENTE',
  'PARCIAL',
  'REMESADO',
  'DEVUELTO',
  'COBRADO',
  'ANULADO',
];
/** Estados en los que un recibo se puede cobrar a mano. */
export const ESTADOS_COBRABLES: readonly EstadoRecibo[] = ['PENDIENTE', 'PARCIAL', 'DEVUELTO'];
/** Medios con los que se cobra a mano; DOMICILIACION solo llega desde una remesa. */
export type MedioCobro = 'EFECTIVO' | 'TRANSFERENCIA' | 'DOMICILIACION';
export const MEDIOS_COBRO: readonly MedioCobro[] = ['EFECTIVO', 'TRANSFERENCIA'];

export type FormaEnvioRemesa = 'FICHERO_SEPA' | 'MANUAL';
export const FORMAS_ENVIO: readonly FormaEnvioRemesa[] = ['FICHERO_SEPA', 'MANUAL'];
export type EstadoRemesa = 'GENERADA' | 'CARGADA' | 'ANULADA';
export type SecuenciaAdeudo = 'FRST' | 'RCUR';
export type MotivoExclusion =
  'SIN_IBAN' | 'SIN_MANDATO' | 'MANDATO_CADUCADO' | 'CUENTA_CAMBIADA' | 'RECIBOS_DEVUELTOS';

export interface ConfiguracionRemesas {
  formaEnvio: FormaEnvioRemesa;
  fechaCobroMinima: string;
  fechaCobroSugerida: string;
  acreedorCompleto: boolean;
  gastosDevolucion: number;
}

/** Códigos de motivo de devolución SEPA que se pueden elegir al marcar a mano (S31). */
export const MOTIVOS_DEVOLUCION: readonly string[] = [
  'MS02',
  'AM04',
  'MD06',
  'AC01',
  'AC04',
  'AC06',
  'AG01',
  'AG02',
  'AM05',
  'BE05',
  'CNOR',
  'DNOR',
  'FF01',
  'MD01',
  'MD02',
  'MD07',
  'MS03',
  'RC01',
  'RR01',
  'RR02',
  'RR03',
  'RR04',
  'SL01',
];
/** Motivos que indican que la cuenta o el mandato del pagador no sirven. */
export const MOTIVOS_CUENTA_INVALIDA: readonly string[] = [
  'AC01',
  'AC04',
  'AC06',
  'AG01',
  'MD01',
  'MD02',
  'MD07',
];

export type OrigenDevolucion = 'IMPORTACION' | 'MANUAL';

export interface DevolucionAdeudo {
  fecha: string;
  motivo: string;
  origen: OrigenDevolucion;
  revisarCuenta: boolean;
  reciboGastosId: string | null;
}

export type TipoIncidenciaDevolucion =
  | 'NO_ENCONTRADO'
  | 'REMESA_NO_CARGADA'
  | 'REMESA_ANULADA'
  | 'YA_DEVUELTO'
  | 'IMPORTE_DISTINTO'
  | 'REPETIDA'
  | 'REMESA_RECHAZADA';

export interface DevolucionPrevista {
  remesaId: string;
  remesaReferencia: string;
  adeudoId: string;
  endToEndId: string;
  pagadorId: string;
  pagadorNumero: number | null;
  titular: string;
  recibos: number;
  importe: number;
  motivo: string;
  revisarCuenta: boolean;
  fecha: string;
}

export interface IncidenciaDevolucion {
  tipo: TipoIncidenciaDevolucion;
  referencia: string;
  motivo: string | null;
  importe: number | null;
}

export interface AnalisisDevoluciones {
  formato: string;
  huella: string;
  importadoEl: string | null;
  devoluciones: DevolucionPrevista[];
  incidencias: IncidenciaDevolucion[];
  otras: number;
  total: number;
  gastosPorDefecto: number;
}

export interface ResultadoDevoluciones {
  importacionId: string;
  devoluciones: number;
  recibos: number;
  importe: number;
  recibosGastos: number;
  gastos: number;
}

export interface ImportacionDevoluciones {
  id: string;
  creado: string;
  formato: string;
  nombreFichero: string | null;
  devoluciones: number;
  incidencias: number;
  importe: number;
  gastos: number;
}

export interface PaginaImportacionesDevolucion {
  elementos: ImportacionDevoluciones[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface DatosDevolucionManual {
  motivo: string;
  fecha: string | null;
  gastos: number | null;
}

export interface ReciboAdeudo {
  id: string;
  numero: string;
  hermanoNombre: string | null;
  concepto: string;
  importe: number;
}

export interface AdeudoRemesa {
  pagadorId: string;
  pagadorNumero: number | null;
  titular: string;
  ibanFinal: string;
  mandatoReferencia: string;
  mandatoFechaFirma: string;
  secuencia: SecuenciaAdeudo;
  concepto: string;
  importe: number;
  recibos: ReciboAdeudo[];
  /** Solo en una remesa ya generada (S31). */
  id?: string | null;
  devolucion?: DevolucionAdeudo | null;
}

export interface ExclusionRemesa {
  pagadorId: string;
  pagadorNumero: number | null;
  titular: string | null;
  motivo: MotivoExclusion;
  recibos: number;
  importe: number;
}

export interface VistaPreviaRemesa {
  fechaCobro: string;
  hasta: string;
  adeudos: AdeudoRemesa[];
  excluidos: ExclusionRemesa[];
  recibos: number;
  total: number;
}

export interface DatosRemesa {
  fechaCobro: string;
  hasta: string | null;
  formaEnvio: FormaEnvioRemesa;
  pagadoresExcluidos: string[];
  totalEsperado: number;
}

export interface RemesaResumen {
  id: string;
  referencia: string;
  formaEnvio: FormaEnvioRemesa;
  fechaCobro: string;
  estado: EstadoRemesa;
  adeudos: number;
  recibos: number;
  total: number;
  creado: string;
  devueltos: number;
  importeDevuelto: number;
}

export interface PaginaRemesas {
  elementos: RemesaResumen[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface DetalleRemesa extends RemesaResumen {
  hasta: string;
  cargada: string | null;
  anulada: string | null;
  motivoAnulacion: string | null;
  cargable: boolean;
  lista: AdeudoRemesa[];
}

export interface Cobro {
  id: string;
  fecha: string;
  importe: number;
  medio: MedioCobro;
  nota: string | null;
  creado: string;
  anulado: string | null;
  motivoAnulacion: string | null;
}

export interface DetalleRecibo {
  recibo: Recibo;
  cobros: Cobro[];
  anulacionMotivo: string | null;
}

export interface DatosCobro {
  fecha?: string;
  importe?: number;
  medio: MedioCobro;
  nota?: string;
  version: number;
}

export interface ResultadoCobro {
  recibos: number;
  importe: number;
}

export interface FilaMorosidad {
  pagadorId: string;
  pagadorNumero: number | null;
  pagadorNombre: string | null;
  recibos: number;
  pendiente: number;
  masAntiguo: string;
  /** Deuda por antigüedad desde el vencimiento (S35). */
  hasta30: number;
  hasta90: number;
  hasta365: number;
  masDeUnAnio: number;
}

export interface PaginaMorosidad {
  elementos: FilaMorosidad[];
  pagina: number;
  tamano: number;
  total: number;
  totalPendiente: number;
  hasta: string;
  hasta30: number;
  hasta90: number;
  hasta365: number;
  masDeUnAnio: number;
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
  deBaja: boolean;
  recibos: Recibo[];
}

export type AlcanceCuotaExtra = 'TODOS' | 'CATEGORIAS' | 'HERMANOS' | 'ASISTENTES';
export const ALCANCES: readonly AlcanceCuotaExtra[] = [
  'TODOS',
  'CATEGORIAS',
  'HERMANOS',
  'ASISTENTES',
];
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
  frecuencia: Fraccionamiento;
  /** Es la cuota de ingreso de un hermano (S50), con su nombre. */
  ingreso: boolean;
  hermano: string | null;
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

/** La convocatoria de una cuota cobrada por asistencia y quién queda fuera (S49). */
export interface AsistenciaCuotaExtra {
  convocatoriaId: string;
  titulo: string | null;
  fecha: string | null;
  celebrada: boolean;
  presentes: number;
  sinFicha: number;
  deBaja: number;
  otraCategoria: number;
  faltantes: HermanoCuotaExtra[];
  /** Hermanos sin nada pendiente en esta cuota. */
  cobrados: string[];
  /** Hermanos con algún recibo de esta cuota en una remesa. */
  enRemesa: string[];
}

export interface VistaCuotaExtra {
  cuota: ResumenCuotaExtra;
  descripcion: string | null;
  categorias: string[];
  hermanos: HermanoCuotaExtra[];
  version: number;
  asistencia: AsistenciaCuotaExtra | null;
}

/** Convocatoria celebrada que se puede cobrar por asistencia; `cuotas`, las que ya la cobran (S49). */
export interface ConvocatoriaCobrable {
  id: string;
  titulo: string;
  fecha: string;
  presentes: number;
  cuotas: number;
}

export interface PaginaConvocatoriasCobrables {
  elementos: ConvocatoriaCobrable[];
  pagina: number;
  tamano: number;
  total: number;
}

export interface DatosCuotaExtra {
  concepto: string;
  descripcion: string | null;
  importe: number;
  fechaCargo: string;
  plazos: number;
  frecuencia: Fraccionamiento;
  alcance: AlcanceCuotaExtra;
  categorias: string[];
  hermanos: string[];
  version: number | null;
  /** Solo con alcance ASISTENTES (S49). */
  convocatoriaId: string | null;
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

/** «2.5» → «2,50», para un campo de importe. */
export function importeEditable(valor: number): string {
  return valor.toFixed(2).replace('.', ',');
}

/**
 * Lee un importe escrito a mano, con coma o punto decimal (muchos teclados de móvil solo tienen el punto):
 * «12,50» y «12.50» son 12,50 €; «1.234,50» y «1.234» (miles con punto) son 1.234,50 € y 1.234 €.
 * Lo que no se puede leer sin dudas («1,234», «1.2.3», «-3») da `null`: nunca se adivina.
 */
export function textoAImporte(texto: string): number | null {
  const limpio = texto.trim().replace(/\s/g, '');
  let numero: string;
  if (/^\d+$/.test(limpio)) {
    numero = limpio;
  } else if (/^\d+[.,]\d{1,2}$/.test(limpio)) {
    // Un solo separador con una o dos cifras detrás: decimal, sea coma o punto.
    numero = limpio.replace(',', '.');
  } else if (/^\d{1,3}(\.\d{3})+(,\d{1,2})?$/.test(limpio)) {
    // Miles con punto y, si acaso, decimales con coma.
    numero = limpio.replace(/\./g, '').replace(',', '.');
  } else {
    return null;
  }
  const valor = Number(numero);
  return Number.isFinite(valor) ? valor : null;
}

/** Convierte lo escrito («12,5», «12.50», «1.234,50») en número, o `null` si no es un importe válido de 0 a 9.999,99. */
export function leerImporte(texto: string): number | null {
  const valor = textoAImporte(texto);
  return valor !== null && valor >= 0 && valor <= 9999.99 ? valor : null;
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

/** En cuántos plazos se puede pagar sin pasar de `maximo` meses (un solo pago siempre se puede). */
export function plazosPosibles(frecuencia: Fraccionamiento, maximo: number): number[] {
  const n = Math.max(1, Math.floor(maximo / MESES_PLAZO[frecuencia]));
  return Array.from({ length: n }, (_, i) => i + 1);
}

/** Suma meses a una fecha ISO; si el día no existe, el último del mes (como el servidor). */
export function sumarMeses(iso: string, meses: number): string {
  const [anio, mes, dia] = iso.split('-').map(Number);
  const total = anio * 12 + (mes - 1) + meses;
  const a = Math.floor(total / 12);
  const m = (total % 12) + 1;
  const ultimo = new Date(a, m, 0).getDate();
  return `${a}-${String(m).padStart(2, '0')}-${String(Math.min(dia, ultimo)).padStart(2, '0')}`;
}

/** Hoy como AAAA-MM-DD. */
export function hoyIso(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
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
    estado?: string,
  ): Promise<PaginaRecibos> {
    let params = new HttpParams().set('pagina', pagina);
    if (estado) params = params.set('estado', estado);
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

  // --- Cuota de ingreso (S50) ---

  configurarIngreso(datos: CuotaIngreso): Promise<CuotasVista> {
    return firstValueFrom(this.http.put<CuotasVista>(`${API}/cuotas/ingreso`, datos));
  }

  ingresoDeHermano(id: string): Promise<IngresoHermano> {
    return firstValueFrom(
      this.http.get<IngresoHermano>(`${API}/cuota-ingreso/hermanos/${encodeURIComponent(id)}`),
    );
  }

  cobrarIngreso(id: string, datos: DatosCobroIngreso): Promise<ResumenEmision> {
    return firstValueFrom(
      this.http.post<ResumenEmision>(
        `${API}/cuota-ingreso/hermanos/${encodeURIComponent(id)}`,
        datos,
      ),
    );
  }

  altasSinIngreso(): Promise<AltaSinIngreso[]> {
    return firstValueFrom(this.http.get<AltaSinIngreso[]>(`${API}/cuota-ingreso/altas-sin-cuota`));
  }

  // --- Cuotas extraordinarias (S28) ---

  /** Con `ingreso`, las cuotas de ingreso; si no, todas las demás. */
  extraordinarias(pagina: number, ingreso = false): Promise<PaginaCuotasExtra> {
    let params = new HttpParams().set('pagina', pagina);
    if (ingreso) params = params.set('ingreso', true);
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

  /** Convocatorias celebradas para cobrar la asistencia (S49). */
  convocatoriasCobrables(pagina = 0): Promise<PaginaConvocatoriasCobrables> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(
      this.http.get<PaginaConvocatoriasCobrables>(`${API}/extraordinarias/convocatorias`, {
        params,
      }),
    );
  }

  /** Añade los presentes que cumplen y aún no tienen recibo (S49). */
  anadirFaltantes(id: string): Promise<ResumenEmision> {
    return firstValueFrom(
      this.http.post<ResumenEmision>(
        `${API}/extraordinarias/${encodeURIComponent(id)}/asistentes`,
        {},
      ),
    );
  }

  /** Apunta quién pagó en mano: cobra lo pendiente de sus recibos de esta cuota (S49). */
  cobrarAsistentes(
    id: string,
    hermanos: string[],
    fecha: string,
    medio: MedioCobro,
    nota: string | null,
  ): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(`${API}/extraordinarias/${encodeURIComponent(id)}/cobros`, {
        hermanos,
        fecha,
        medio,
        nota,
      }),
    );
  }

  buscarHermanos(texto: string): Promise<HermanoCuotaExtra[]> {
    const params = new HttpParams().set('texto', texto);
    return firstValueFrom(
      this.http.get<HermanoCuotaExtra[]>(`${API}/extraordinarias/buscar-hermanos`, { params }),
    );
  }

  // --- Cobros, anulaciones, PDF y morosidad (S29) ---

  detalleRecibo(id: string): Promise<DetalleRecibo> {
    return firstValueFrom(this.http.get<DetalleRecibo>(`${API}/recibos/${encodeURIComponent(id)}`));
  }

  cobrar(id: string, datos: DatosCobro): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(`${API}/recibos/${encodeURIComponent(id)}/cobros`, datos),
    );
  }

  cobrarConjunto(
    recibos: { id: string; version: number }[],
    medio: MedioCobro,
    fecha: string | undefined,
    nota: string | undefined,
  ): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(`${API}/cobros/conjunto`, { recibos, medio, fecha, nota }),
    );
  }

  anularCobro(id: string, motivo: string): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(`${API}/cobros/${encodeURIComponent(id)}/anulacion`, {
        motivo,
      }),
    );
  }

  anularRecibo(id: string, motivo: string, version: number): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(`${API}/recibos/${encodeURIComponent(id)}/anulacion`, {
        motivo,
        version,
      }),
    );
  }

  anularPendientesDeBaja(hermanoId: string, motivo: string): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(
        `${API}/hermanos/${encodeURIComponent(hermanoId)}/recibos-pendientes/anulacion`,
        { motivo },
      ),
    );
  }

  async pdfRecibo(id: string): Promise<void> {
    const r = await firstValueFrom(
      this.http.get(`${API}/recibos/${encodeURIComponent(id)}/pdf`, {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'recibo.pdf'));
  }

  async pdfRecibos(ids: string[]): Promise<void> {
    const r = await firstValueFrom(
      this.http.post(
        `${API}/recibos/pdf`,
        { recibos: ids },
        { observe: 'response', responseType: 'blob' },
      ),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'recibos.pdf'));
  }

  morosidad(
    ejercicio: number | undefined,
    hasta: string,
    pagina: number,
  ): Promise<PaginaMorosidad> {
    let params = new HttpParams().set('pagina', pagina);
    if (ejercicio !== undefined) params = params.set('ejercicio', ejercicio);
    if (hasta) params = params.set('hasta', hasta);
    return firstValueFrom(this.http.get<PaginaMorosidad>(`${API}/morosidad`, { params }));
  }

  morosidadDePagador(
    pagadorId: string,
    ejercicio: number | undefined,
    hasta: string,
  ): Promise<Recibo[]> {
    let params = new HttpParams();
    if (ejercicio !== undefined) params = params.set('ejercicio', ejercicio);
    if (hasta) params = params.set('hasta', hasta);
    return firstValueFrom(
      this.http.get<Recibo[]>(`${API}/morosidad/${encodeURIComponent(pagadorId)}`, { params }),
    );
  }

  async excelMorosidad(ejercicio: number | undefined, hasta: string): Promise<void> {
    let params = new HttpParams();
    if (ejercicio !== undefined) params = params.set('ejercicio', ejercicio);
    if (hasta) params = params.set('hasta', hasta);
    const r = await firstValueFrom(
      this.http.get(`${API}/morosidad/excel`, {
        params,
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'morosidad.xlsx'));
  }

  // --- Remesas (S30) ---------------------------------------------------------------------------

  configuracionRemesas(): Promise<ConfiguracionRemesas> {
    return firstValueFrom(this.http.get<ConfiguracionRemesas>(`${API}/remesas/configuracion`));
  }

  configurarRemesas(
    formaEnvio: FormaEnvioRemesa,
    gastosDevolucion?: number,
  ): Promise<ConfiguracionRemesas> {
    return firstValueFrom(
      this.http.put<ConfiguracionRemesas>(`${API}/remesas/configuracion`, {
        formaEnvio,
        ...(gastosDevolucion === undefined ? {} : { gastosDevolucion }),
      }),
    );
  }

  vistaPreviaRemesa(fechaCobro: string, hasta: string | null): Promise<VistaPreviaRemesa> {
    return firstValueFrom(
      this.http.post<VistaPreviaRemesa>(`${API}/remesas/vista-previa`, { fechaCobro, hasta }),
    );
  }

  generarRemesa(datos: DatosRemesa): Promise<DetalleRemesa> {
    return firstValueFrom(this.http.post<DetalleRemesa>(`${API}/remesas`, datos));
  }

  remesas(pagina: number): Promise<PaginaRemesas> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(this.http.get<PaginaRemesas>(`${API}/remesas`, { params }));
  }

  remesa(id: string): Promise<DetalleRemesa> {
    return firstValueFrom(this.http.get<DetalleRemesa>(`${API}/remesas/${encodeURIComponent(id)}`));
  }

  cargarRemesa(id: string): Promise<DetalleRemesa> {
    return firstValueFrom(
      this.http.post<DetalleRemesa>(`${API}/remesas/${encodeURIComponent(id)}/carga`, {}),
    );
  }

  /** `confirmado`: el banco no la cobró (se pide si ya se descargó o llegó su fecha de cobro). */
  anularRemesa(id: string, motivo: string, confirmado = false): Promise<DetalleRemesa> {
    return firstValueFrom(
      this.http.post<DetalleRemesa>(`${API}/remesas/${encodeURIComponent(id)}/anulacion`, {
        motivo,
        confirmado,
      }),
    );
  }

  /** El banco rechazó la remesa cargada entera: todos sus cargos pendientes quedan devueltos. */
  rechazarRemesa(id: string, datos: DatosDevolucionManual): Promise<DetalleRemesa> {
    return firstValueFrom(
      this.http.post<DetalleRemesa>(`${API}/remesas/${encodeURIComponent(id)}/rechazo`, datos),
    );
  }

  async ficheroRemesa(id: string): Promise<void> {
    const r = await firstValueFrom(
      this.http.get(`${API}/remesas/${encodeURIComponent(id)}/xml`, {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, 'remesa.xml'));
  }

  async relacionRemesa(id: string, formato: 'XLSX' | 'PDF'): Promise<void> {
    const params = new HttpParams().set('formato', formato);
    const r = await firstValueFrom(
      this.http.get(`${API}/remesas/${encodeURIComponent(id)}/relacion`, {
        params,
        observe: 'response',
        responseType: 'blob',
      }),
    );
    const defecto = formato === 'PDF' ? 'remesa.pdf' : 'remesa.xlsx';
    guardarFichero(r.body ?? new Blob(), nombreDeDescarga(r, defecto));
  }

  // --- Devoluciones (S31) -----------------------------------------------------------------------

  analizarDevoluciones(fichero: File): Promise<AnalisisDevoluciones> {
    const datos = new FormData();
    datos.append('fichero', fichero);
    return firstValueFrom(
      this.http.post<AnalisisDevoluciones>(`${API}/devoluciones/analisis`, datos),
    );
  }

  aplicarDevoluciones(
    fichero: File,
    huella: string,
    totalEsperado: number,
    gastos: number,
  ): Promise<ResultadoDevoluciones> {
    const datos = new FormData();
    datos.append('fichero', fichero);
    datos.append('huella', huella);
    datos.append('totalEsperado', String(totalEsperado));
    datos.append('gastos', String(gastos));
    return firstValueFrom(this.http.post<ResultadoDevoluciones>(`${API}/devoluciones`, datos));
  }

  historialDevoluciones(pagina: number): Promise<PaginaImportacionesDevolucion> {
    const params = new HttpParams().set('pagina', pagina);
    return firstValueFrom(
      this.http.get<PaginaImportacionesDevolucion>(`${API}/devoluciones`, { params }),
    );
  }

  marcarDevolucion(
    remesa: string,
    adeudo: string,
    datos: DatosDevolucionManual,
  ): Promise<DetalleRemesa> {
    return firstValueFrom(
      this.http.post<DetalleRemesa>(
        `${API}/remesas/${encodeURIComponent(remesa)}/adeudos/${encodeURIComponent(adeudo)}/devolucion`,
        datos,
      ),
    );
  }

  volverARemesar(recibos: string[], confirmado: boolean): Promise<ResultadoCobro> {
    return firstValueFrom(
      this.http.post<ResultadoCobro>(`${API}/recibos/volver-a-remesar`, { recibos, confirmado }),
    );
  }
}
