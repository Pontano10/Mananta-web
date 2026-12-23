import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { aplicarErroresServidor, errorDe } from '../../../shared/formulario/formulario';
import { euros, fechaCorta } from '../tesoreria/tesoreria.service';
import { CausaRectificacion, FacturaDetalle, FacturacionService } from './facturacion.service';
import { LineaForm, LineasFactura, datosDe, nuevaLinea, rutaControl, totalDe } from './lineas';

type Accion = 'rectificar' | 'anular' | 'reenviar';

/** Una factura emitida (S43): datos, PDF, qué dijo Hacienda, y rectificar, anular o reenviar. */
@Component({
  selector: 'mn-factura',
  imports: [
    DatePipe,
    Enfocar,
    EstadoContenido,
    LineasFactura,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './factura.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './facturacion.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FacturaPagina {
  private readonly servicio = inject(FacturacionService);
  private readonly sesion = inject(SesionService);

  /** De la ruta. */
  readonly id = input.required<string>();

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly errorDe = errorDe;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly factura = signal<FacturaDetalle | null>(null);
  protected readonly accion = signal<Accion | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  private clave = '';

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('FACTURACION:EDITAR');
  });

  protected readonly rectificacion = new FormGroup({
    sentido: new FormControl<'BAJA' | 'SUBE'>('BAJA', { nonNullable: true }),
    causa: new FormControl<CausaRectificacion>('IMPORTE_O_IVA', { nonNullable: true }),
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(500)],
    }),
    lineas: new FormArray<LineaForm>([nuevaLinea()]),
  });
  protected readonly anulacion = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(500)],
    }),
  });
  private readonly valores = toSignal(this.rectificacion.valueChanges);
  /** Diferencia con IVA que dejará la rectificativa, con su signo. */
  protected readonly diferencia = computed(() => {
    this.valores();
    return this.signo() * totalDe(this.rectificacion.controls.lineas);
  });

  constructor() {
    // Al pasar de una factura a su rectificativa cambia el id, no el componente.
    effect(() => {
      const id = this.id();
      untracked(() => {
        this.accion.set(null);
        this.aviso.set(null);
        void this.cargar(id);
      });
    });
  }

  private signo(): 1 | -1 {
    return this.rectificacion.controls.sentido.value === 'BAJA' ? -1 : 1;
  }

  protected async cargar(id: string = this.id()): Promise<void> {
    this.estado.set('cargando');
    try {
      const f = await this.servicio.factura(id);
      if (id !== this.id()) return;
      this.factura.set(f);
      this.estado.set('listo');
    } catch {
      if (id === this.id()) this.estado.set('error');
    }
  }

  protected abrir(accion: Accion): void {
    const f = this.factura();
    if (!f) return;
    this.clave = crypto.randomUUID();
    this.error.set(null);
    this.aviso.set(null);
    this.anulacion.reset();
    const lineas = this.rectificacion.controls.lineas;
    lineas.clear();
    lineas.push(nuevaLinea());
    this.rectificacion.reset();
    lineas.at(0).controls.tratamiento.setValue(f.lineas[0].tratamiento);
    this.accion.set(accion);
  }

  protected cancelar(): void {
    const accion = this.accion();
    this.accion.set(null);
    enfocarPorId('fac-' + accion);
  }

  protected async descargar(): Promise<void> {
    const f = this.factura();
    if (!f || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.descargarPdf(f.id, f.numero);
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async rectificar(): Promise<void> {
    if (this.rectificacion.invalid) {
      this.rectificacion.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const v = this.rectificacion.getRawValue();
    await this.ejecutar('facturacion.rectificar.hecho', async (f) => {
      await this.servicio.rectificar(f.id, {
        clave: this.clave,
        causa: v.causa,
        motivo: v.motivo.trim(),
        lineas: datosDe(this.rectificacion.controls.lineas, this.signo()),
      });
      return this.servicio.factura(f.id);
    });
  }

  protected async anular(): Promise<void> {
    if (this.anulacion.invalid) {
      this.anulacion.markAllAsTouched();
      this.error.set('facturacion.anular.falta_motivo');
      return;
    }
    const motivo = this.anulacion.getRawValue().motivo.trim();
    await this.ejecutar('facturacion.anular.hecho', (f) => this.servicio.anular(f.id, motivo));
  }

  protected async reenviar(): Promise<void> {
    await this.ejecutar('facturacion.reenviar.hecho', (f) => this.servicio.reenviar(f.id));
  }

  private async ejecutar(
    hecho: string,
    tarea: (f: FacturaDetalle) => Promise<FacturaDetalle>,
  ): Promise<void> {
    const f = this.factura();
    if (!f || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.factura.set(await tarea(f));
      this.accion.set(null);
      this.aviso.set(hecho);
      enfocarPorId('fac-aviso');
    } catch (err) {
      if (esErrorApi(err)) {
        aplicarErroresServidor(err.campos, (n) => this.rectificacion.get(rutaControl(n)));
        this.error.set(err.clave);
      } else {
        this.error.set('errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }
}
