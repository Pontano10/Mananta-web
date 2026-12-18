import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  CategoriaMovimiento,
  CuentaTesoreria,
  Ejercicio,
  FiltroLibro,
  LibroService,
  Movimiento,
  PaginaMovimientos,
  TIPOS_MOVIMIENTO,
  TipoMovimiento,
} from './libro.service';
import { InformesService } from './informes.service';
import { MovimientoForm } from './movimiento-form';
import { euros, fechaCorta } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

const FECHA = /^\d{4}-\d{2}-\d{2}$/;

/** Filtro inicial del libro a partir de la URL (enlaces de los informes, S35); lo que no es válido se ignora. */
export function filtroLibroDeUrl(params: Record<string, string | undefined>): FiltroLibro {
  const filtro: FiltroLibro = {};
  const ejercicio = params['ejercicio'];
  if (ejercicio && /^\d{4}$/.test(ejercicio)) filtro.ejercicio = Number(ejercicio);
  if (params['cuenta']) filtro.cuenta = params['cuenta'];
  if (params['categoria']) filtro.categoria = params['categoria'];
  const tipo = params['tipo'];
  if (tipo === 'INGRESO' || tipo === 'GASTO' || tipo === 'TRASPASO') filtro.tipo = tipo;
  if (params['desde'] && FECHA.test(params['desde'])) filtro.desde = params['desde'];
  if (params['hasta'] && FECHA.test(params['hasta'])) filtro.hasta = params['hasta'];
  return filtro;
}

/** Libro de ingresos y gastos del ejercicio, con filtros, totales y saldos por cuenta (S33). */
@Component({
  selector: 'mn-libro',
  imports: [Enfocar, EstadoContenido, MatButtonModule, MovimientoForm, RouterLink, TranslatePipe],
  templateUrl: './libro.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LibroPagina implements OnInit {
  private readonly servicio = inject(LibroService);
  private readonly sesion = inject(SesionService);
  private readonly informes = inject(InformesService);
  private readonly ruta = inject(ActivatedRoute);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly tipos = TIPOS_MOVIMIENTO;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaMovimientos | null>(null);
  protected readonly ejercicios = signal<Ejercicio[]>([]);
  protected readonly cuentas = signal<CuentaTesoreria[]>([]);
  protected readonly categorias = signal<CategoriaMovimiento[]>([]);
  protected readonly filtro = signal<FiltroLibro>({});
  protected readonly numeroPagina = signal(0);
  /** Formulario abierto: tipo de alta o movimiento en edición. */
  protected readonly nuevo = signal<TipoMovimiento | null>(null);
  protected readonly editando = signal<Movimiento | null>(null);
  protected readonly borrando = signal<Movimiento | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly descargando = signal(false);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly ejercicioVisto = computed(() => {
    const n = this.filtro().ejercicio;
    const lista = this.ejercicios();
    const elegido =
      n === undefined ? lista.find((e) => this.esActual(e)) : lista.find((e) => e.ejercicio === n);
    return elegido ?? lista[0] ?? null;
  });
  protected readonly abierto = computed(() => this.ejercicioVisto()?.estado !== 'CERRADO');
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  async ngOnInit(): Promise<void> {
    this.filtro.set(filtroLibroDeUrl(this.ruta.snapshot.queryParams));
    try {
      const [ejercicios, cuentas, categorias] = await Promise.all([
        this.servicio.ejercicios(),
        this.servicio.cuentas(),
        this.servicio.categorias(),
      ]);
      this.ejercicios.set(ejercicios);
      this.cuentas.set(cuentas);
      this.categorias.set(categorias);
    } catch {
      this.estado.set('error');
      return;
    }
    await this.cargar();
  }

  private esActual(e: Ejercicio): boolean {
    const hoy = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
    return e.inicio <= hoy && hoy <= e.fin;
  }

  /** Número de la última carga pedida: una respuesta más antigua que llegue tarde se descarta. */
  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const p = await this.servicio.movimientos(this.filtro(), this.numeroPagina());
      if (carga !== this.cargaActual) return;
      this.pagina.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected async recargarEjercicios(): Promise<void> {
    try {
      this.ejercicios.set(await this.servicio.ejercicios());
    } catch {
      // Los saldos se quedan como estaban; el libro ya se ha recargado.
    }
  }

  protected filtrar(cambio: Partial<FiltroLibro>): void {
    const siguiente: FiltroLibro = { ...this.filtro(), ...cambio };
    for (const clave of Object.keys(siguiente) as (keyof FiltroLibro)[]) {
      if (siguiente[clave] === '' || siguiente[clave] === undefined) delete siguiente[clave];
    }
    this.filtro.set(siguiente);
    this.numeroPagina.set(0);
    void this.cargar();
  }

  /** El libro con los filtros puestos, en Excel (S35). */
  protected async descargarExcel(): Promise<void> {
    if (this.descargando()) return;
    this.descargando.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await this.informes.libroExcel(this.filtro());
      this.aviso.set('tesoreria.comun.descargado');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(false);
    }
  }

  protected quitarFechas(): void {
    this.filtrar({ desde: undefined, hasta: undefined });
  }

  protected elegirEjercicio(valor: string): void {
    this.filtrar({ ejercicio: valor ? Number(valor) : undefined });
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected abrir(tipo: TipoMovimiento): void {
    this.editando.set(null);
    this.borrando.set(null);
    this.aviso.set(null);
    this.nuevo.set(tipo);
  }

  protected editar(m: Movimiento): void {
    this.nuevo.set(null);
    this.borrando.set(null);
    this.aviso.set(null);
    this.editando.set(m);
  }

  protected cerrarFormulario(): void {
    this.nuevo.set(null);
    this.editando.set(null);
  }

  protected async guardado(): Promise<void> {
    this.aviso.set(this.editando() ? 'tesoreria.libro.cambiado' : 'tesoreria.libro.creado');
    this.cerrarFormulario();
    await Promise.all([this.cargar(), this.recargarEjercicios()]);
  }

  protected async borrar(): Promise<void> {
    const m = this.borrando();
    if (!m || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.borrarMovimiento(m);
      this.borrando.set(null);
      this.aviso.set('tesoreria.libro.borrado');
      await Promise.all([this.cargar(), this.recargarEjercicios()]);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  /** Importe con signo según cómo afecta al resultado: los gastos restan. */
  protected importeConSigno(m: Movimiento): number {
    return m.tipo === 'GASTO' ? -m.importe : m.importe;
  }
}
