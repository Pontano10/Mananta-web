import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CobrosService, CuotaEntidad, euros, fechaCorta, nombreMes } from './cobros.service';

type Accion = 'cobrar' | 'anular' | 'reintentar';

/** Hoy en Madrid, «2027-01-05». */
export function hoyMadrid(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
}

/**
 * Cuotas mensuales de Mananta (S39): sin entidad, las de todas que hay que resolver (pendientes y devueltas); con
 * entidad, todas las suyas. Acciones: volver a cobrar una devuelta, cobrada por transferencia y anular.
 */
import { errorDe } from '../../../shared/formulario/formulario';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
@Component({
  selector: 'mn-cuotas-lista',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './cuotas-lista.html',
  styleUrls: ['../entidades/entidades.scss', '../planes/planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CuotasLista implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(CobrosService);

  /** Entidad de la ficha; sin ella, las cuotas por resolver de todas. */
  readonly entidad = input<string | null>(null);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly cuotas = signal<CuotaEntidad[]>([]);
  protected readonly abierta = signal<{ id: string; accion: Accion } | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly formulario = new FormGroup({
    fecha: new FormControl('', { nonNullable: true }),
    motivo: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(300)] }),
  });
  protected readonly euros = euros;
  protected readonly nombreMes = nombreMes;
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    void this.cargar();
  }

  async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const pagina = await this.servicio.cuotas(this.entidad());
      this.cuotas.set(pagina.elementos);
      this.estado.set(pagina.elementos.length === 0 ? 'vacio' : 'listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected resoluble(c: CuotaEntidad): boolean {
    return c.estado === 'PENDIENTE' || c.estado === 'DEVUELTA';
  }

  protected abrir(c: CuotaEntidad, accion: Accion): void {
    this.formulario.reset({ fecha: hoyMadrid(), motivo: '' });
    this.error.set(null);
    this.aviso.set(null);
    this.abierta.set({ id: c.id, accion });
  }

  protected cerrar(): void {
    const abierta = this.abierta();
    this.abierta.set(null);
    if (abierta) enfocarPorId(abierta.accion + '-' + abierta.id);
  }

  protected async reintentar(c: CuotaEntidad): Promise<void> {
    await this.hacer(() => this.servicio.reintentar(c.id), 'plataforma.cobros.cuotas.reintento_ok');
  }

  protected async confirmar(c: CuotaEntidad): Promise<void> {
    const abierta = this.abierta();
    if (!abierta) return;
    const v = this.formulario.getRawValue();
    if (abierta.accion === 'reintentar') {
      await this.reintentar(c);
    } else if (abierta.accion === 'cobrar') {
      if (!v.fecha) {
        this.formulario.controls.fecha.setErrors({ required: true });
        this.formulario.controls.fecha.markAsTouched();
        return;
      }
      await this.hacer(
        () => this.servicio.cobrar(c.id, v.fecha),
        'plataforma.cobros.cuotas.cobro_ok',
      );
    } else {
      if (!v.motivo.trim()) {
        this.formulario.controls.motivo.setErrors({ required: true });
        this.formulario.controls.motivo.markAsTouched();
        return;
      }
      await this.hacer(
        () => this.servicio.anularCuota(c.id, v.motivo.trim()),
        'plataforma.cobros.cuotas.anulada_ok',
      );
    }
  }

  private async hacer(accion: () => Promise<CuotaEntidad>, ok: string): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const nueva = await accion();
      this.cuotas.update((lista) => lista.map((c) => (c.id === nueva.id ? nueva : c)));
      this.abierta.set(null);
      this.aviso.set(ok);
      enfocarPorId('aviso-cuotas');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
