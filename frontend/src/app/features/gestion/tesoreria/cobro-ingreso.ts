import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { PlazosPago } from './plazos-pago';
import {
  CuotaIngreso,
  DatosCobroIngreso,
  MESES_PLAZO,
  euros,
  fechaCorta,
  importeEditable,
  leerImporte,
  repartoEnPlazos,
  sumarMeses,
} from './tesoreria.service';

let siguiente = 0;

/**
 * Campos para cobrar la cuota de ingreso a un hermano (S50): salen con lo que tiene puesto la entidad y se pueden
 * cambiar en cada caso. No lleva formulario propio para poder ir dentro del alta de la ficha.
 */
@Component({
  selector: 'mn-cobro-ingreso',
  imports: [PlazosPago, TranslatePipe],
  templateUrl: './cobro-ingreso.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CobroIngreso {
  readonly configuracion = input.required<CuotaIngreso>();
  /** Fecha propuesta para el primer cobro; se respeta la que elija quien cobra. */
  readonly fecha = input.required<string>();
  /** Si se propone cobrar por el banco; se respeta lo que elija quien cobra. */
  readonly porBanco = input(false);

  protected readonly id = `cobro-ingreso-${siguiente++}`;
  protected readonly formas = ['DOMICILIACION', 'VENTANILLA'] as const;
  protected readonly concepto = linkedSignal(() => this.configuracion().concepto);
  protected readonly importe = linkedSignal(() => {
    const importe = this.configuracion().importe;
    return importe === null ? '' : importeEditable(importe);
  });
  protected readonly frecuencia = linkedSignal(() => this.configuracion().frecuencia);
  protected readonly plazos = linkedSignal(() => this.configuracion().plazos);
  protected readonly fechaElegida = signal<string | null>(null);
  protected readonly formaElegida = signal<DatosCobroIngreso['formaPago'] | null>(null);
  protected readonly intentado = signal(false);

  protected readonly primerCobro = computed(() => this.fechaElegida() ?? this.fecha());
  protected readonly formaPago = computed(
    () => this.formaElegida() ?? (this.porBanco() ? 'DOMICILIACION' : 'VENTANILLA'),
  );
  private readonly importeLeido = computed(() => {
    const v = leerImporte(this.importe());
    return v !== null && v >= 0.01 * this.plazos() ? v : null;
  });
  protected readonly errorConcepto = computed(() => this.intentado() && !this.concepto().trim());
  protected readonly errorImporte = computed(
    () => (this.intentado() || this.importe() !== '') && this.importeLeido() === null,
  );
  protected readonly errorFecha = computed(() => this.intentado() && !this.primerCobro());

  /** Qué se va a cobrar, en una frase. */
  protected readonly resumen = computed(() => {
    const importe = this.importeLeido();
    const primero = this.primerCobro();
    if (importe === null || !primero) return null;
    const n = this.plazos();
    const { normal, ultimo } = repartoEnPlazos(importe, n);
    const fin = sumarMeses(primero, (n - 1) * MESES_PLAZO[this.frecuencia()]);
    return {
      clave:
        n === 1
          ? 'tesoreria.ingreso.resumen_unico'
          : normal === ultimo
            ? 'tesoreria.ingreso.resumen'
            : 'tesoreria.ingreso.resumen_ultimo',
      datos: {
        plazos: n,
        importe: euros(normal),
        ultimo: euros(ultimo),
        desde: fechaCorta(primero),
        hasta: fechaCorta(fin),
      },
    };
  });

  /** Lo que hay que enviar, o `null` (y marca los errores) si falta algo. */
  leer(): Omit<DatosCobroIngreso, 'previas'> | null {
    this.intentado.set(true);
    const importe = this.importeLeido();
    const concepto = this.concepto().trim();
    if (importe === null || !concepto || !this.primerCobro()) return null;
    return {
      concepto,
      importe,
      frecuencia: this.frecuencia(),
      plazos: this.plazos(),
      primerCobro: this.primerCobro(),
      formaPago: this.formaPago(),
    };
  }
}
