import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { claveCampo, fechaHora } from '../../portal/portal.service';
import { nombreCompleto } from './censo.service';
import { SolicitudDetalle, SolicitudesService } from './solicitudes.service';

type Accion = 'aplicar' | 'rechazar' | null;

/**
 * Una solicitud de cambio de datos (S20): valor actual y propuesto de cada campo; con `CENSO:EDITAR`,
 * aplicarla (vuelca los cambios a la ficha) o rechazarla con un motivo que se envía al hermano.
 */
@Component({
  selector: 'mn-solicitud-detalle',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './solicitud-detalle.html',
  styleUrl: './solicitudes-cambio.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SolicitudDetallePagina implements OnInit {
  private readonly servicio = inject(SolicitudesService);
  private readonly sesion = inject(SesionService);

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly nombreCompleto = nombreCompleto;
  protected readonly claveCampo = claveCampo;
  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly solicitud = signal<SolicitudDetalle | null>(null);
  protected readonly accion = signal<Accion>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly ok = signal<string | null>(null);
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:EDITAR');
  });
  protected readonly motivo = inject(FormBuilder).nonNullable.group({
    motivo: ['', [Validators.required, Validators.maxLength(500)]],
  });

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.solicitud.set(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected elegir(accion: Accion): void {
    this.error.set(null);
    this.ok.set(null);
    this.motivo.reset();
    this.accion.set(accion);
  }

  protected async aplicar(): Promise<void> {
    await this.resolver(() => this.servicio.aplicar(this.id()), 'censo.solicitudes.aplicada');
  }

  protected async rechazar(): Promise<void> {
    const motivo = this.motivo.getRawValue().motivo.trim();
    if (!motivo) {
      this.motivo.controls.motivo.setValue('');
      this.motivo.markAllAsTouched();
      return;
    }
    await this.resolver(
      () => this.servicio.rechazar(this.id(), motivo),
      'censo.solicitudes.rechazada',
    );
  }

  private async resolver(llamada: () => Promise<SolicitudDetalle>, mensaje: string): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.solicitud.set(await llamada());
      this.ok.set(mensaje);
      this.accion.set(null);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      this.accion.set(null);
      if (esErrorApi(e) && e.codigo === 'solicitud_resuelta') await this.cargar();
    } finally {
      this.ocupado.set(false);
    }
  }
}
