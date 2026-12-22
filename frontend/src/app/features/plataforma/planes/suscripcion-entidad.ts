import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { TramosPlan } from '../../../shared/tramos-plan/tramos-plan';
import { Plan, PlanesService, SuscripcionEntidad, euros } from './planes.service';

/** Bloque «Suscripción» de la ficha de una entidad: plan, hermanos activos, cuota y cambio de plan (S38). */
import { errorDe } from '../../../shared/formulario/formulario';
import { fechaCorta } from '../cobros/cobros.service';
@Component({
  selector: 'mn-suscripcion-entidad',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatSelectModule,
    ReactiveFormsModule,
    TramosPlan,
    TranslatePipe,
  ],
  templateUrl: './suscripcion-entidad.html',
  styleUrl: '../entidades/entidades.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SuscripcionEntidadBloque implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(PlanesService);

  readonly entidad = input.required<string>();

  protected readonly suscripcion = signal<SuscripcionEntidad | null>(null);
  protected readonly planes = signal<Plan[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly formulario = new FormGroup({ plan: new FormControl<string | null>(null) });
  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.error.set(null);
    try {
      const [suscripcion, planes] = await Promise.all([
        this.servicio.suscripcion(this.entidad()),
        this.servicio.listar(),
      ]);
      this.planes.set(planes);
      this.mostrar(suscripcion);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected async cambiarPlan(): Promise<void> {
    if (this.guardando()) return;
    this.error.set(null);
    this.aviso.set(null);
    this.guardando.set(true);
    try {
      this.mostrar(
        await this.servicio.cambiarPlan(this.entidad(), this.formulario.controls.plan.value),
      );
      this.aviso.set('plataforma.suscripciones.plan_cambiado');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.guardando.set(false);
    }
  }

  private mostrar(suscripcion: SuscripcionEntidad): void {
    this.suscripcion.set(suscripcion);
    this.formulario.controls.plan.setValue(suscripcion.cuota.planId);
  }
}
