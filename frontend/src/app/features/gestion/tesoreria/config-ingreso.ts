import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { PlazosPago } from './plazos-pago';
import {
  CuotaIngreso,
  TesoreriaService,
  euros,
  importeEditable,
  leerImporte,
  plazosPosibles,
  repartoEnPlazos,
} from './tesoreria.service';

/** Duraciones máximas que se ofrecen, en meses: de uno a cinco años. */
const DURACIONES = [12, 18, 24, 36, 48, 60];

/** Configuración de la cuota de ingreso y de la duración máxima de los pagos a plazos (S50). */
@Component({
  selector: 'mn-config-ingreso',
  imports: [MatButtonModule, PlazosPago, TranslatePipe],
  templateUrl: './config-ingreso.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfigIngreso {
  private readonly servicio = inject(TesoreriaService);

  readonly ingreso = input.required<CuotaIngreso>();
  readonly puedeEditar = input(false);
  readonly guardada = output<CuotaIngreso>();

  protected readonly activa = linkedSignal(() => this.ingreso().activa);
  protected readonly concepto = linkedSignal(() => this.ingreso().concepto);
  protected readonly importe = linkedSignal(() => {
    const importe = this.ingreso().importe;
    return importe === null ? '' : importeEditable(importe);
  });
  protected readonly frecuencia = linkedSignal(() => this.ingreso().frecuencia);
  protected readonly plazos = linkedSignal(() => this.ingreso().plazos);
  protected readonly duracion = linkedSignal(() => this.ingreso().duracionMaxima);
  protected readonly ocupado = signal(false);
  protected readonly intentado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal(false);

  protected readonly duraciones = computed(() => {
    const actual = this.ingreso().duracionMaxima;
    return DURACIONES.includes(actual) ? DURACIONES : [...DURACIONES, actual].sort((a, b) => a - b);
  });
  private readonly importeLeido = computed(() => {
    const v = leerImporte(this.importe());
    return v !== null && v >= 0.01 * this.plazos() ? v : null;
  });
  protected readonly errorConcepto = computed(() => this.intentado() && !this.concepto().trim());
  protected readonly errorImporte = computed(() =>
    this.importe().trim() === '' ? this.intentado() && this.activa() : this.importeLeido() === null,
  );
  protected readonly reparto = computed(() => {
    const v = this.importeLeido();
    if (v === null || this.plazos() === 1) return null;
    const { normal, ultimo } = repartoEnPlazos(v, this.plazos());
    return normal === ultimo ? null : { normal: euros(normal), ultimo: euros(ultimo) };
  });

  protected cambiarDuracion(valor: string): void {
    this.duracion.set(Number(valor));
    const caben = plazosPosibles(this.frecuencia(), this.duracion()).length;
    this.plazos.set(Math.min(this.plazos(), caben));
  }

  protected async guardar(): Promise<void> {
    this.intentado.set(true);
    this.aviso.set(false);
    this.error.set(null);
    if (this.ocupado() || this.errorConcepto() || this.errorImporte()) return;
    this.ocupado.set(true);
    try {
      const v = await this.servicio.configurarIngreso({
        activa: this.activa(),
        concepto: this.concepto().trim(),
        importe: this.importeLeido(),
        frecuencia: this.frecuencia(),
        plazos: this.plazos(),
        duracionMaxima: this.duracion(),
      });
      this.guardada.emit(v.ingreso);
      this.aviso.set(true);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
