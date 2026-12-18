import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  Comparativa,
  EstadoTesoreria,
  FormatoInforme,
  InformeDescargable,
  InformeResultados,
  InformesService,
  ParametrosInforme,
  porcentaje,
} from './informes.service';
import { CuentaTesoreria, Ejercicio, LibroService } from './libro.service';
import { MorosidadPagina } from './morosidad';
import { euros, fechaCorta } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

export type Pestana = 'resultados' | 'estado' | 'morosidad' | 'comparativa';
export const PESTANAS: readonly Pestana[] = ['resultados', 'estado', 'morosidad', 'comparativa'];
const MAX_COMPARATIVA = 5;

/** Estado de la página a partir de la URL; lo que no es válido se ignora. */
export function opcionesDeUrl(params: Record<string, string | undefined>): {
  pestana: Pestana;
  ejercicio?: number;
  cuenta?: string;
  meses: boolean;
  desde?: number;
  hasta?: number;
} {
  const numero = (v: string | undefined) =>
    v && /^\d{4}$/.test(v) ? Number.parseInt(v, 10) : undefined;
  const pestana = (PESTANAS as readonly string[]).includes(params['pestana'] ?? '')
    ? (params['pestana'] as Pestana)
    : 'resultados';
  return {
    pestana,
    ejercicio: numero(params['ejercicio']),
    cuenta: params['cuenta'] || undefined,
    meses: params['meses'] === '1',
    desde: numero(params['desde']),
    hasta: numero(params['hasta']),
  };
}

/**
 * Informes de tesorería (S35): cuenta de ingresos y gastos, estado de tesorería, morosidad y comparativa entre
 * ejercicios, cada uno con su descarga en Excel y PDF. Lo elegido queda en la URL.
 */
@Component({
  selector: 'mn-informes',
  imports: [Enfocar, EstadoContenido, MatButtonModule, MorosidadPagina, RouterLink, TranslatePipe],
  templateUrl: './informes.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InformesPagina implements OnInit {
  private readonly servicio = inject(InformesService);
  private readonly libro = inject(LibroService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly porcentaje = porcentaje;
  protected readonly pestanas = PESTANAS;
  protected readonly pestana = signal<Pestana>('resultados');
  protected readonly ejercicio = signal<number | undefined>(undefined);
  protected readonly cuenta = signal<string | undefined>(undefined);
  protected readonly meses = signal(false);
  protected readonly desde = signal<number | undefined>(undefined);
  protected readonly hasta = signal<number | undefined>(undefined);

  protected readonly ejercicios = signal<Ejercicio[]>([]);
  protected readonly cuentas = signal<CuentaTesoreria[]>([]);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly resultados = signal<InformeResultados | null>(null);
  protected readonly tesoreria = signal<EstadoTesoreria | null>(null);
  protected readonly comparativa = signal<Comparativa | null>(null);
  protected readonly descargando = signal(false);
  protected readonly descargado = signal(false);
  protected readonly error = signal<string | null>(null);

  /** Ejercicios para la comparativa, del más antiguo al más reciente. */
  protected readonly anios = computed(() =>
    [...this.ejercicios()].map((e) => e.ejercicio).sort((a, b) => a - b),
  );
  protected readonly etiquetas = computed(() => {
    const mapa = new Map<number, string>();
    for (const e of this.ejercicios()) mapa.set(e.ejercicio, e.etiqueta);
    return mapa;
  });
  protected readonly provisional = computed(() => {
    switch (this.pestana()) {
      case 'resultados':
        return this.resultados()?.provisional ?? false;
      case 'estado':
        return this.tesoreria()?.provisional ?? false;
      case 'comparativa':
        return this.comparativa()?.ejercicios.some((e) => e.provisional) ?? false;
      default:
        return false;
    }
  });

  async ngOnInit(): Promise<void> {
    const o = opcionesDeUrl(this.ruta.snapshot.queryParams);
    this.pestana.set(o.pestana);
    this.ejercicio.set(o.ejercicio);
    this.cuenta.set(o.cuenta);
    this.meses.set(o.meses);
    this.desde.set(o.desde);
    this.hasta.set(o.hasta);
    try {
      const [ejercicios, cuentas] = await Promise.all([
        this.libro.ejercicios(),
        this.libro.cuentas(),
      ]);
      this.ejercicios.set(ejercicios);
      this.cuentas.set(cuentas);
    } catch {
      this.estado.set('error');
      return;
    }
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.error.set(null);
    if (this.pestana() === 'morosidad') {
      this.estado.set('listo');
      return;
    }
    this.estado.set('cargando');
    try {
      switch (this.pestana()) {
        case 'resultados':
          this.resultados.set(await this.servicio.resultados(this.ejercicio(), this.cuenta()));
          break;
        case 'estado':
          this.tesoreria.set(await this.servicio.estado(this.ejercicio()));
          break;
        case 'comparativa':
          this.comparativa.set(await this.servicio.comparativa(this.desde(), this.hasta()));
          break;
      }
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && e.estado !== 0 && e.estado < 500) {
        this.error.set(e.clave);
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected elegir(p: Pestana): void {
    if (p === this.pestana()) return;
    this.pestana.set(p);
    void this.actualizarUrl();
    void this.cargar();
  }

  /** Flechas izquierda/derecha entre pestañas (patrón ARIA de pestañas). */
  protected teclaPestana(evento: KeyboardEvent, actual: Pestana): void {
    const i = PESTANAS.indexOf(actual);
    let siguiente: number | null = null;
    if (evento.key === 'ArrowRight') siguiente = (i + 1) % PESTANAS.length;
    if (evento.key === 'ArrowLeft') siguiente = (i - 1 + PESTANAS.length) % PESTANAS.length;
    if (evento.key === 'Home') siguiente = 0;
    if (evento.key === 'End') siguiente = PESTANAS.length - 1;
    if (siguiente === null) return;
    evento.preventDefault();
    const destino = PESTANAS[siguiente];
    this.elegir(destino);
    queueMicrotask(() => document.getElementById(`pestana-${destino}`)?.focus());
  }

  protected cambiarEjercicio(valor: string): void {
    this.ejercicio.set(valor ? Number.parseInt(valor, 10) : undefined);
    void this.actualizarUrl();
    void this.cargar();
  }

  protected cambiarCuenta(valor: string): void {
    this.cuenta.set(valor || undefined);
    void this.actualizarUrl();
    void this.cargar();
  }

  protected cambiarMeses(valor: boolean): void {
    this.meses.set(valor);
    void this.actualizarUrl();
  }

  protected cambiarRango(campo: 'desde' | 'hasta', valor: string): void {
    const n = valor ? Number.parseInt(valor, 10) : undefined;
    (campo === 'desde' ? this.desde : this.hasta).set(n);
    const d = this.desde();
    const h = this.hasta();
    if (d !== undefined && h !== undefined && (d > h || h - d + 1 > MAX_COMPARATIVA)) {
      this.error.set('tesoreria.informes.comparativa.rango');
      return;
    }
    void this.actualizarUrl();
    void this.cargar();
  }

  /** Enlace al libro con el ejercicio (y la categoría y el mes, si se dan) ya filtrados. */
  protected filtroLibro(
    categoria?: string,
    desde?: string,
    hasta?: string,
  ): Record<string, string> {
    const r = this.resultados();
    const q: Record<string, string> = {};
    if (r) q['ejercicio'] = String(r.ejercicio);
    if (r?.cuentaId) q['cuenta'] = r.cuentaId;
    if (categoria) q['categoria'] = categoria;
    if (desde) q['desde'] = desde;
    if (hasta) q['hasta'] = hasta;
    return q;
  }

  protected nombreMes(mes: number): string {
    return `tesoreria.informes.mes.${mes}`;
  }

  protected async descargar(formato: FormatoInforme): Promise<void> {
    if (this.descargando()) return;
    this.descargando.set(true);
    this.descargado.set(false);
    this.error.set(null);
    try {
      const p = this.pestana();
      if (p === 'morosidad') return;
      const valores: ParametrosInforme =
        p === 'comparativa'
          ? { desde: this.desde(), hasta: this.hasta() }
          : p === 'resultados'
            ? { ejercicio: this.ejercicio(), cuenta: this.cuenta(), meses: this.meses() }
            : { ejercicio: this.ejercicio() };
      await this.servicio.descargar(p as InformeDescargable, formato, valores);
      this.descargado.set(true);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(false);
    }
  }

  private actualizarUrl(): Promise<boolean> {
    const queryParams: Record<string, string | null> = {
      pestana: this.pestana() === 'resultados' ? null : this.pestana(),
      ejercicio: this.ejercicio() ? String(this.ejercicio()) : null,
      cuenta: this.cuenta() ?? null,
      meses: this.meses() ? '1' : null,
      desde: this.desde() ? String(this.desde()) : null,
      hasta: this.hasta() ? String(this.hasta()) : null,
    };
    return this.router.navigate([], { relativeTo: this.ruta, queryParams, replaceUrl: true });
  }
}
