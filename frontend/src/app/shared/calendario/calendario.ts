/**
 * Cálculos de fechas del calendario (S22). Todo trabaja con días `aaaa-mm-dd` de Europe/Madrid como
 * texto, sin zonas horarias del navegador: la conversión a instantes la hace el servidor.
 */

export type TipoVista = 'mes' | 'semana' | 'lista';
export const VISTAS: readonly TipoVista[] = ['mes', 'semana', 'lista'];

export type VisibilidadEvento = 'TODOS' | 'SOLO_CARGOS';

export interface TipoActo {
  id: string;
  nombre: string;
}

/** Evento tal como lo devuelve la API (gestión y portal). */
export interface Evento {
  id: string;
  titulo: string;
  tipoActo: TipoActo | null;
  inicio: string;
  fin: string;
  todoElDia: boolean;
  fechaInicio: string;
  horaInicio: string | null;
  fechaFin: string;
  horaFin: string | null;
  lugar: string | null;
  descripcion: string | null;
  visibilidad: VisibilidadEvento;
  cancelado: boolean;
  /** Quién lo creó (S24): los de una convocatoria solo se cambian desde Secretaría. */
  origen?: 'MANUAL' | 'CONVOCATORIA';
  origenId?: string | null;
}

export interface Rango {
  desde: string;
  hasta: string;
}

/** Hoy en Europe/Madrid como `aaaa-mm-dd`. */
export function hoyEnMadrid(ahora: Date = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(ahora);
}

/** ¿Es un día `aaaa-mm-dd` válido? */
export function esDia(texto: string | null | undefined): texto is string {
  if (!texto || !/^\d{4}-\d{2}-\d{2}$/.test(texto)) return false;
  const [a, m, d] = texto.split('-').map(Number);
  const f = new Date(Date.UTC(a, m - 1, d));
  return f.getUTCFullYear() === a && f.getUTCMonth() === m - 1 && f.getUTCDate() === d;
}

function aFecha(dia: string): Date {
  const [a, m, d] = dia.split('-').map(Number);
  return new Date(Date.UTC(a, m - 1, d));
}

function aDia(fecha: Date): string {
  return fecha.toISOString().slice(0, 10);
}

export function sumarDias(dia: string, n: number): string {
  const f = aFecha(dia);
  f.setUTCDate(f.getUTCDate() + n);
  return aDia(f);
}

/** Primer día del mes de `dia`, más `n` meses. */
export function sumarMeses(dia: string, n: number): string {
  const f = aFecha(dia);
  return aDia(new Date(Date.UTC(f.getUTCFullYear(), f.getUTCMonth() + n, 1)));
}

/** Día de la semana empezando en lunes: 0 = lunes … 6 = domingo. */
export function diaSemana(dia: string): number {
  return (aFecha(dia).getUTCDay() + 6) % 7;
}

export function lunesDe(dia: string): string {
  return sumarDias(dia, -diaSemana(dia));
}

export function primeroDeMes(dia: string): string {
  return dia.slice(0, 8) + '01';
}

export function ultimoDeMes(dia: string): string {
  return sumarDias(sumarMeses(dia, 1), -1);
}

/** Seis semanas (42 días) desde el lunes de la semana en que empieza el mes. */
export function rejillaMes(dia: string): string[][] {
  const inicio = lunesDe(primeroDeMes(dia));
  return Array.from({ length: 6 }, (_, s) =>
    Array.from({ length: 7 }, (_, d) => sumarDias(inicio, s * 7 + d)),
  );
}

export function diasSemana(dia: string): string[] {
  const lunes = lunesDe(dia);
  return Array.from({ length: 7 }, (_, i) => sumarDias(lunes, i));
}

/** Días que hay que pedir al servidor para pintar una vista. */
export function rangoDe(vista: TipoVista, dia: string): Rango {
  switch (vista) {
    case 'mes': {
      const rejilla = rejillaMes(dia);
      return { desde: rejilla[0][0], hasta: rejilla[5][6] };
    }
    case 'semana': {
      const dias = diasSemana(dia);
      return { desde: dias[0], hasta: dias[6] };
    }
    case 'lista':
      return { desde: primeroDeMes(dia), hasta: ultimoDeMes(dia) };
  }
}

/** Día al que se va con «anterior» (-1) o «siguiente» (+1). */
export function mover(vista: TipoVista, dia: string, delta: -1 | 1): string {
  return vista === 'semana' ? sumarDias(dia, 7 * delta) : sumarMeses(dia, delta);
}

/** Eventos que ocupan un día (los de varios días salen en cada uno), ya ordenados por inicio. */
export function eventosDelDia(eventos: readonly Evento[], dia: string): Evento[] {
  return eventos.filter((e) => e.fechaInicio <= dia && dia <= e.fechaFin);
}

/** Días con algún evento dentro de [desde, hasta], en orden. */
export function diasConEventos(eventos: readonly Evento[], rango: Rango): string[] {
  const dias: string[] = [];
  for (let d = rango.desde; d <= rango.hasta; d = sumarDias(d, 1)) {
    if (eventosDelDia(eventos, d).length) dias.push(d);
  }
  return dias;
}

/** «lunes, 3 de marzo de 2030». */
export function diaLargo(dia: string, idioma = 'es-ES'): string {
  return new Intl.DateTimeFormat(idioma, {
    timeZone: 'UTC',
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  }).format(aFecha(dia));
}

/** «marzo de 2030». */
export function mesLargo(dia: string, idioma = 'es-ES'): string {
  return new Intl.DateTimeFormat(idioma, {
    timeZone: 'UTC',
    month: 'long',
    year: 'numeric',
  }).format(aFecha(dia));
}

/** Nombres cortos de los días, de lunes a domingo: «lun», «mar»… */
export function nombresDias(idioma = 'es-ES'): string[] {
  const formato = new Intl.DateTimeFormat(idioma, { timeZone: 'UTC', weekday: 'short' });
  // 2024-01-01 fue lunes.
  return Array.from({ length: 7 }, (_, i) => formato.format(aFecha(sumarDias('2024-01-01', i))));
}

/** «3 mar» para títulos de la semana. */
export function diaCorto(dia: string, idioma = 'es-ES'): string {
  return new Intl.DateTimeFormat(idioma, {
    timeZone: 'UTC',
    day: 'numeric',
    month: 'short',
  }).format(aFecha(dia));
}

/** «19:00» a partir de «19:00:00». */
export function hora(texto: string | null): string {
  return texto ? texto.slice(0, 5) : '';
}

/** «19:00–21:00», «19:00» o, si dura varios días, «27/02 19:00 – 01/03 13:00». Vacío si es de todo el día. */
export function horario(e: Evento): string {
  if (e.todoElDia) return '';
  const inicio = hora(e.horaInicio);
  if (!e.horaFin) return inicio;
  if (e.fechaInicio === e.fechaFin) return `${inicio}–${hora(e.horaFin)}`;
  return `${diaMes(e.fechaInicio)} ${inicio} – ${diaMes(e.fechaFin)} ${hora(e.horaFin)}`;
}

/** «27/02». */
function diaMes(dia: string): string {
  return `${dia.slice(8, 10)}/${dia.slice(5, 7)}`;
}

/** Fechas del evento: «lunes, 3 de marzo de 2030» o «del … al …» si dura varios días. */
export function fechas(e: Evento, idioma = 'es-ES'): { desde: string; hasta: string | null } {
  return {
    desde: diaLargo(e.fechaInicio, idioma),
    hasta: e.fechaFin !== e.fechaInicio ? diaLargo(e.fechaFin, idioma) : null,
  };
}

/**
 * Vista y día a partir de los parámetros de la URL; si faltan o no valen, hoy y la vista por defecto
 * (lista en el móvil, mes en pantallas anchas).
 */
export function posicionInicial(
  vista: string | null | undefined,
  dia: string | null | undefined,
  movil: boolean,
): { vista: TipoVista; dia: string } {
  return {
    vista: VISTAS.includes(vista as TipoVista) ? (vista as TipoVista) : movil ? 'lista' : 'mes',
    dia: esDia(dia) ? dia : hoyEnMadrid(),
  };
}

/** ¿Pantalla estrecha? (mismo corte que los estilos del calendario). */
export function esMovil(): boolean {
  return typeof matchMedia === 'function' && matchMedia('(max-width: 599px)').matches;
}
