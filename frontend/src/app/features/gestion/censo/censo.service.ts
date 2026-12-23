import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { FiltrosCenso, filtrosAApi } from './filtros-censo';
import { Invitacion } from '../../plataforma/entidades/invitaciones.service';
import { guardarFichero, nombreDeDescarga } from '../../../shared/descarga/descarga';

export type Sexo = 'MUJER' | 'HOMBRE' | 'OTRO';
export type EstadoHermano = 'ACTIVO' | 'BAJA';
export type MotivoBaja = 'VOLUNTARIA' | 'IMPAGO' | 'FALLECIMIENTO' | 'EXPULSION' | 'OTRO';
export type FiltroEstado = 'ACTIVO' | 'BAJA' | 'TODOS';
export type OrdenCenso = 'NUMERO' | 'NOMBRE' | 'ANTIGUEDAD';
export type ReglaAntiguedad = 'PERIODO_ACTUAL' | 'SUMA_PERIODOS' | 'PRIMERA_ALTA';
export const MOTIVOS_BAJA: readonly MotivoBaja[] = [
  'VOLUNTARIA',
  'IMPAGO',
  'FALLECIMIENTO',
  'EXPULSION',
  'OTRO',
];
export type EstadoAccesoHermano =
  'SIN_ACCESO' | 'INVITACION_PENDIENTE' | 'CON_ACCESO' | 'BLOQUEADO';

/** Acceso a la aplicación vinculado a una ficha. */
export interface AccesoHermano {
  estado: EstadoAccesoHermano;
  membresiaId: string | null;
  invitacionId: string | null;
  email: string | null;
  perfiles: string[];
  caduca: string | null;
}

/** Antigüedad según la regla de la entidad (S16); de baja, hasta la fecha de la baja. */
export interface AntiguedadHermano {
  desde: string;
  anios: number;
  meses: number;
}

/** Periodo de pertenencia: de un alta o reingreso a su baja, o abierto. */
export interface PeriodoHermano {
  id: string;
  fechaAlta: string;
  fechaBaja: string | null;
  motivoBaja: MotivoBaja | null;
  observacionBaja: string | null;
}

export interface DatosBaja {
  fecha: string | null;
  motivo: MotivoBaja;
  observacion: string | null;
}

export interface DatosPeriodo {
  fechaAlta: string;
  fechaBaja: string | null;
  motivoBaja: MotivoBaja | null;
  observacionBaja: string | null;
}

/** Categoría de cuota de la entidad (S17). */
export interface CategoriaCuota {
  id: string;
  nombre: string;
  activa: boolean;
  porDefecto: boolean;
  /** Fichas que la tienen (0 cuando viene dentro de una ficha). */
  hermanos: number;
}

/** Otro hermano citado en una ficha: su pagador o aquellos de los que es pagador (S17). */
export interface HermanoReferencia {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  estado: EstadoHermano;
}

export type EstadoMandato = 'VIGENTE' | 'CANCELADO' | 'CADUCADO';
export type MotivoCancelacionMandato =
  'PETICION_DEUDOR' | 'CUENTA_RETIRADA' | 'BAJA_HERMANO' | 'CADUCIDAD' | 'OTRO';
/** Motivos que se pueden elegir a mano (los demás los pone la aplicación). */
export const MOTIVOS_CANCELACION: readonly MotivoCancelacionMandato[] = ['PETICION_DEUDOR', 'OTRO'];
export type AvisoCobro =
  'CUENTA_SIN_MANDATO' | 'CUENTA_CAMBIADA' | 'MANDATO_SIN_USO' | 'PAGADOR_SIN_MANDATO';

/** Mandato SEPA (esquema CORE) del titular de la cuenta (S17). */
export interface MandatoSepa {
  id: string;
  referencia: string;
  fechaFirma: string;
  tipo: string;
  estado: EstadoMandato;
  fechaUltimoCobro: string | null;
  fechaCancelacion: string | null;
  motivoCancelacion: MotivoCancelacionMandato | null;
  observacion: string | null;
  /** Vigente y sin cobros: aún se pueden corregir la referencia y la fecha. */
  editable: boolean;
}

export interface DatosMandato {
  referencia: string;
  fechaFirma: string;
  observacion: string | null;
}

/** Propuesta de renumeración por antigüedad: solo trae las fichas cuyo número cambia. */
export interface Renumeracion {
  huella: string;
  total: number;
  cambios: {
    id: string;
    nombre: string;
    apellido1: string;
    apellido2: string | null;
    estado: EstadoHermano;
    numeroActual: number;
    numeroNuevo: number;
  }[];
}

/** Fila del censo: sin datos sensibles. */
export interface HermanoListado {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  estado: EstadoHermano;
  email: string | null;
  acceso: EstadoAccesoHermano;
  fechaBaja: string | null;
  antiguedad: AntiguedadHermano;
}

export interface PaginaHermanos {
  elementos: HermanoListado[];
  pagina: number;
  tamano: number;
  total: number;
}

/** Ficha completa. El IBAN nunca llega entero: solo sus cuatro últimos caracteres. */
export interface FichaHermano {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  dni: string | null;
  fechaNacimiento: string | null;
  sexo: Sexo | null;
  fechaAlta: string;
  estado: EstadoHermano;
  email: string | null;
  telefono: string | null;
  direccion: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  provincia: string | null;
  ibanFinal: string | null;
  observaciones: string | null;
  actualizado: string;
  acceso: AccesoHermano;
  fechaBaja: string | null;
  motivoBaja: MotivoBaja | null;
  antiguedad: AntiguedadHermano;
  periodos: PeriodoHermano[];
  categoria: CategoriaCuota | null;
  pagador: HermanoReferencia | null;
  dependientes: HermanoReferencia[];
  mandato: MandatoSepa | null;
  avisosCobro: AvisoCobro[];
  /** Supresión de sus datos (S44), o `null` si no se han suprimido. */
  supresion: SupresionHermano | null;
}

/** Supresión de los datos de una ficha (S44). */
export interface SupresionHermano {
  suprimidoEl: string;
  conservarHasta: string;
  anonimizadoEl: string | null;
}

/** Comprobación previa a suprimir (S44): qué lo impide y hasta cuándo se conservaría lo bloqueado. */
export interface SupresionPrevia {
  posible: boolean;
  impedimentos: string[];
  conservarHasta: string;
}

/** Datos de alta o edición. En la edición, `iban` vacío deja la cuenta que hay. */
export interface DatosHermano {
  numero: number | null;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  dni: string | null;
  fechaNacimiento: string | null;
  sexo: Sexo | null;
  fechaAlta: string | null;
  email: string | null;
  telefono: string | null;
  direccion: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  provincia: string | null;
  iban: string | null;
  quitarIban: boolean;
  observaciones: string | null;
  /** Vacía en el alta: la de por defecto; en la edición, deja la que tiene. */
  categoriaId: string | null;
  /** Vacío: se paga sus cuotas él. */
  pagadorId: string | null;
}

const HERMANOS = '/api/censo/hermanos';
const RENUMERACION = '/api/censo/renumeracion';
const CATEGORIAS = '/api/censo/categorias';

/** Fichas del censo de la entidad activa (S15) y sus altas y bajas (S16). */
@Injectable({ providedIn: 'root' })
export class CensoService {
  private readonly http = inject(HttpClient);

  listar(
    buscar: string,
    pagina: number,
    estado: FiltroEstado = 'TODOS',
    orden: OrdenCenso = 'NUMERO',
    categoria: string | null = null,
  ): Promise<PaginaHermanos> {
    let params = new HttpParams().set('pagina', pagina).set('estado', estado).set('orden', orden);
    if (buscar.trim()) params = params.set('buscar', buscar.trim());
    if (categoria) params = params.set('categoria', categoria);
    return firstValueFrom(this.http.get<PaginaHermanos>(HERMANOS, { params }));
  }

  /** Censo con todos los filtros (S19). */
  listarConFiltros(filtros: FiltrosCenso, pagina: number): Promise<PaginaHermanos> {
    const params = filtrosAApi(filtros, new HttpParams().set('pagina', pagina));
    return firstValueFrom(this.http.get<PaginaHermanos>(HERMANOS, { params }));
  }

  ver(id: string): Promise<FichaHermano> {
    return firstValueFrom(this.http.get<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}`));
  }

  /** Todos sus datos en JSON para entregárselos (S44). Lo guarda el navegador. */
  async exportarDatos(id: string): Promise<void> {
    const respuesta = await firstValueFrom(
      this.http.get(`${HERMANOS}/${encodeURIComponent(id)}/datos-personales`, {
        observe: 'response',
        responseType: 'blob',
      }),
    );
    guardarFichero(respuesta.body ?? new Blob(), nombreDeDescarga(respuesta, 'datos-hermano.json'));
  }

  /** Qué impide suprimir sus datos y hasta cuándo se conservaría lo bloqueado (S44). */
  comprobarSupresion(id: string): Promise<SupresionPrevia> {
    return firstValueFrom(
      this.http.get<SupresionPrevia>(`${HERMANOS}/${encodeURIComponent(id)}/supresion`),
    );
  }

  /** Suprime sus datos; `numero` es el del hermano, escrito para confirmar (S44). */
  suprimirDatos(id: string, numero: number): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.post<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}/supresion`, { numero }),
    );
  }

  async siguienteNumero(): Promise<number> {
    const r = await firstValueFrom(
      this.http.get<{ numero: number }>(`${HERMANOS}/siguiente-numero`),
    );
    return r.numero;
  }

  crear(datos: DatosHermano): Promise<FichaHermano> {
    return firstValueFrom(this.http.post<FichaHermano>(HERMANOS, datos));
  }

  guardar(id: string, datos: DatosHermano): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.put<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}`, datos),
    );
  }

  darAcceso(id: string, perfiles: string[]): Promise<Invitacion> {
    return firstValueFrom(
      this.http.post<Invitacion>(`${HERMANOS}/${encodeURIComponent(id)}/acceso`, { perfiles }),
    );
  }

  vincular(id: string, membresiaId: string): Promise<AccesoHermano> {
    return firstValueFrom(
      this.http.put<AccesoHermano>(`${HERMANOS}/${encodeURIComponent(id)}/acceso`, {
        membresiaId,
      }),
    );
  }

  desvincular(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${HERMANOS}/${encodeURIComponent(id)}/acceso`));
  }

  // --- Altas, bajas y antigüedad (S16)

  darDeBaja(id: string, datos: DatosBaja): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.post<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}/baja`, datos),
    );
  }

  reingresar(id: string, fecha: string | null): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.post<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}/reingreso`, { fecha }),
    );
  }

  anadirPeriodo(id: string, datos: DatosPeriodo): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.post<FichaHermano>(`${HERMANOS}/${encodeURIComponent(id)}/periodos`, datos),
    );
  }

  corregirPeriodo(id: string, periodo: string, datos: DatosPeriodo): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.put<FichaHermano>(
        `${HERMANOS}/${encodeURIComponent(id)}/periodos/${encodeURIComponent(periodo)}`,
        datos,
      ),
    );
  }

  borrarPeriodo(id: string, periodo: string): Promise<FichaHermano> {
    return firstValueFrom(
      this.http.delete<FichaHermano>(
        `${HERMANOS}/${encodeURIComponent(id)}/periodos/${encodeURIComponent(periodo)}`,
      ),
    );
  }

  // --- Categorías, pagador y mandato (S17)

  categorias(): Promise<CategoriaCuota[]> {
    return firstValueFrom(this.http.get<CategoriaCuota[]>(CATEGORIAS));
  }

  mandatos(id: string): Promise<MandatoSepa[]> {
    return firstValueFrom(
      this.http.get<MandatoSepa[]>(`${HERMANOS}/${encodeURIComponent(id)}/mandatos`),
    );
  }

  async referenciaSugerida(id: string): Promise<string> {
    const r = await firstValueFrom(
      this.http.get<{ referencia: string }>(
        `${HERMANOS}/${encodeURIComponent(id)}/mandatos/referencia-sugerida`,
      ),
    );
    return r.referencia;
  }

  crearMandato(id: string, datos: DatosMandato): Promise<MandatoSepa> {
    return firstValueFrom(
      this.http.post<MandatoSepa>(`${HERMANOS}/${encodeURIComponent(id)}/mandatos`, datos),
    );
  }

  corregirMandato(id: string, mandato: string, datos: DatosMandato): Promise<MandatoSepa> {
    return firstValueFrom(
      this.http.put<MandatoSepa>(
        `${HERMANOS}/${encodeURIComponent(id)}/mandatos/${encodeURIComponent(mandato)}`,
        datos,
      ),
    );
  }

  cancelarMandato(
    id: string,
    mandato: string,
    motivo: MotivoCancelacionMandato,
    observacion: string | null,
  ): Promise<MandatoSepa> {
    return firstValueFrom(
      this.http.post<MandatoSepa>(
        `${HERMANOS}/${encodeURIComponent(id)}/mandatos/${encodeURIComponent(mandato)}/cancelacion`,
        { motivo, observacion },
      ),
    );
  }

  propuestaRenumeracion(): Promise<Renumeracion> {
    return firstValueFrom(this.http.get<Renumeracion>(RENUMERACION));
  }

  renumerar(huella: string): Promise<Renumeracion> {
    return firstValueFrom(this.http.post<Renumeracion>(RENUMERACION, { huella }));
  }
}

/** «Apellido1 Apellido2, Nombre», como se ordena un censo. */
export function nombreCompleto(
  h: Pick<HermanoListado, 'nombre' | 'apellido1' | 'apellido2'>,
): string {
  const apellidos = [h.apellido1, h.apellido2].filter((a) => !!a).join(' ');
  return `${apellidos}, ${h.nombre}`;
}

/** Fecha ISO (AAAA-MM-DD) en formato español (DD/MM/AAAA), sin pasar por zonas horarias. */
export function fechaCorta(iso: string | null): string {
  if (!iso) return '';
  const [a, m, d] = iso.split('-');
  return `${d}/${m}/${a}`;
}
