import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  AnalisisDevoluciones,
  PaginaImportacionesDevolucion,
  ResultadoDevoluciones,
  TesoreriaService,
  euros,
  fechaCorta,
  importeEditable,
  leerImporte,
} from './tesoreria.service';

const TAMANO_MAXIMO = 5 * 1024 * 1024;
/** Errores cuyo texto útil lo da el servidor (qué falla en el fichero). */
const CON_DETALLE = new Set(['fichero_no_valido', 'demasiadas_filas']);

/**
 * Devoluciones de los cargos de las remesas (S31): subir el fichero del banco (pain.002), revisar qué se va a
 * marcar como devuelto y aplicarlo, con gastos opcionales; y el historial de ficheros importados.
 */
@Component({
  selector: 'mn-devoluciones',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './devoluciones.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DevolucionesPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly historial = signal<PaginaImportacionesDevolucion | null>(null);
  protected readonly numeroPagina = signal(0);
  protected readonly fichero = signal<File | null>(null);
  protected readonly analisis = signal<AnalisisDevoluciones | null>(null);
  protected readonly cargarGastos = signal(false);
  protected readonly gastosTexto = signal('');
  protected readonly ocupado = signal<'analizando' | 'aplicando' | null>(null);
  protected readonly error = signal<{ clave: string; detalle?: string } | null>(null);
  protected readonly resultado = signal<ResultadoDevoluciones | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly gastos = computed(() =>
    this.cargarGastos() ? leerImporte(this.gastosTexto()) : 0,
  );
  protected readonly gastosValidos = computed(() => {
    const g = this.gastos();
    return g !== null && g <= 100;
  });
  protected readonly puedeAplicar = computed(() => {
    const a = this.analisis();
    return (
      !!a && !a.importadoEl && a.devoluciones.length > 0 && this.gastosValidos() && !this.ocupado()
    );
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.historial();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const p = await this.servicio.historialDevoluciones(this.numeroPagina());
      this.historial.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async elegir(evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const fichero = entrada.files?.[0] ?? null;
    this.analisis.set(null);
    this.resultado.set(null);
    this.error.set(null);
    this.fichero.set(null);
    if (!fichero) return;
    if (fichero.size > TAMANO_MAXIMO) {
      this.error.set({ clave: 'errores.fichero_demasiado_grande' });
      entrada.value = '';
      return;
    }
    this.fichero.set(fichero);
    this.ocupado.set('analizando');
    try {
      const a = await this.servicio.analizarDevoluciones(fichero);
      this.analisis.set(a);
      this.cargarGastos.set(a.gastosPorDefecto > 0);
      this.gastosTexto.set(a.gastosPorDefecto > 0 ? importeEditable(a.gastosPorDefecto) : '');
    } catch (e) {
      this.ponerError(e);
    } finally {
      this.ocupado.set(null);
    }
  }

  protected async aplicar(): Promise<void> {
    const a = this.analisis();
    const f = this.fichero();
    const gastos = this.gastos();
    if (!a || !f || gastos === null || !this.puedeAplicar()) return;
    this.ocupado.set('aplicando');
    this.error.set(null);
    try {
      this.resultado.set(await this.servicio.aplicarDevoluciones(f, a.huella, a.total, gastos));
      this.analisis.set(null);
      this.fichero.set(null);
      this.vaciarSelector();
      this.numeroPagina.set(0);
      await this.cargar();
    } catch (e) {
      this.ponerError(e);
    } finally {
      this.ocupado.set(null);
    }
  }

  protected descartar(): void {
    this.analisis.set(null);
    this.fichero.set(null);
    this.error.set(null);
    this.vaciarSelector();
  }

  /** Sin vaciarlo, volver a elegir el mismo fichero no avisa del cambio y no pasa nada. */
  private vaciarSelector(): void {
    const entrada = document.getElementById('fichero-devoluciones') as HTMLInputElement | null;
    if (entrada) entrada.value = '';
  }

  protected fechaHora(instante: string): string {
    return new Intl.DateTimeFormat('es-ES', {
      dateStyle: 'short',
      timeStyle: 'short',
      timeZone: 'Europe/Madrid',
    }).format(new Date(instante));
  }

  private ponerError(e: unknown): void {
    if (esErrorApi(e)) {
      this.error.set({
        clave: e.clave,
        detalle: CON_DETALLE.has(e.codigo) ? e.detalle : undefined,
      });
    } else {
      this.error.set({ clave: 'errores.desconocido' });
    }
  }
}
