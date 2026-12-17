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
  ConfiguracionRemesas,
  FORMAS_ENVIO,
  FormaEnvioRemesa,
  PaginaRemesas,
  TesoreriaService,
  euros,
  fechaCorta,
  importeEditable,
  leerImporte,
} from './tesoreria.service';

/** Remesas de la entidad y forma de envío por defecto (S30). */
@Component({
  selector: 'mn-remesas',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './remesas.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RemesasPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly formas = FORMAS_ENVIO;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaRemesas | null>(null);
  protected readonly numeroPagina = signal(0);
  protected readonly configuracion = signal<ConfiguracionRemesas | null>(null);
  protected readonly forma = signal<FormaEnvioRemesa>('FICHERO_SEPA');
  /** Gastos de devolución por defecto, como se escriben (S31). */
  protected readonly gastosTexto = signal('');
  protected readonly gastos = computed(() => {
    const t = this.gastosTexto().trim();
    if (!t) return 0;
    const v = leerImporte(t);
    return v !== null && v <= 100 ? v : null;
  });
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [pagina, configuracion] = await Promise.all([
        this.servicio.remesas(this.numeroPagina()),
        this.servicio.configuracionRemesas(),
      ]);
      this.pagina.set(pagina);
      this.configuracion.set(configuracion);
      this.forma.set(configuracion.formaEnvio);
      this.gastosTexto.set(
        configuracion.gastosDevolucion > 0 ? importeEditable(configuracion.gastosDevolucion) : '',
      );
      this.estado.set(pagina.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async guardarForma(): Promise<void> {
    const gastos = this.gastos();
    if (this.ocupado()) return;
    if (gastos === null) {
      this.error.set('tesoreria.devoluciones.gastos_error');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.configuracion.set(await this.servicio.configurarRemesas(this.forma(), gastos));
      this.aviso.set('tesoreria.remesas.config_guardada');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
