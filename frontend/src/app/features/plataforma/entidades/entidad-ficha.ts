import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  ESTADOS_ENTIDAD,
  EntidadesService,
  EstadoEntidad,
  FichaEntidad,
} from './entidades.service';
import { textoONulo } from '../../../shared/formulario/formulario';
import { InvitacionesEntidad } from './invitaciones-entidad';
import { DomiciliacionEntidadBloque } from '../cobros/domiciliacion-entidad';
import { SuscripcionEntidadBloque } from '../planes/suscripcion-entidad';
import { NavegacionPlataforma } from '../navegacion-plataforma';

/** Estados que dejan a los miembros sin poder trabajar: piden confirmación. */
const ESTADOS_RESTRICTIVOS = new Set<EstadoEntidad>(['SUSPENDIDA', 'SOLO_LECTURA']);

/** Ficha de una entidad: datos, perfiles, logotipo, cambio de estado (S08) e invitaciones (S09). */
@Component({
  selector: 'mn-entidad-ficha',
  imports: [
    EstadoContenido,
    InvitacionesEntidad,
    SuscripcionEntidadBloque,
    DomiciliacionEntidadBloque,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    NavegacionPlataforma,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './entidad-ficha.html',
  styleUrl: './entidades.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EntidadFichaPagina implements OnInit {
  protected readonly servicio = inject(EntidadesService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly id = input.required<string>();

  protected readonly estados = ESTADOS_ENTIDAD;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly ficha = signal<FichaEntidad | null>(null);

  protected readonly cambioEstado = this.fb.group({
    estado: this.fb.control<EstadoEntidad>('ACTIVA', Validators.required),
    motivo: ['', [Validators.required, Validators.maxLength(500)]],
    finPrueba: [''],
  });
  /** Pendiente de confirmar un estado que deja a los miembros sin trabajar. */
  protected readonly confirmando = signal(false);
  protected readonly guardandoEstado = signal(false);
  protected readonly errorEstado = signal<string | null>(null);
  protected readonly avisoEstado = signal<string | null>(null);

  protected readonly subiendo = signal(false);
  protected readonly errorLogotipo = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.mostrar(await this.servicio.ver(this.id()));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async cambiarEstado(): Promise<void> {
    if (this.guardandoEstado()) return;
    this.errorEstado.set(null);
    this.avisoEstado.set(null);
    if (this.cambioEstado.invalid) {
      this.cambioEstado.markAllAsTouched();
      this.errorEstado.set('plataforma.entidades.motivo_obligatorio');
      return;
    }
    const valor = this.cambioEstado.getRawValue();
    if (ESTADOS_RESTRICTIVOS.has(valor.estado) && !this.confirmando()) {
      this.confirmando.set(true);
      return;
    }
    this.guardandoEstado.set(true);
    try {
      this.mostrar(
        await this.servicio.cambiarEstado(this.id(), {
          estado: valor.estado,
          motivo: valor.motivo.trim(),
          finPrueba: valor.estado === 'PRUEBA' ? textoONulo(valor.finPrueba) : null,
        }),
      );
      this.cambioEstado.controls.motivo.reset('');
      this.avisoEstado.set('plataforma.entidades.estado_cambiado');
    } catch (e) {
      this.errorEstado.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.confirmando.set(false);
      this.guardandoEstado.set(false);
    }
  }

  protected cancelarConfirmacion(): void {
    this.confirmando.set(false);
  }

  protected async subirLogotipo(evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const fichero = entrada.files?.[0];
    if (!fichero || this.subiendo()) return;
    this.errorLogotipo.set(null);
    this.subiendo.set(true);
    try {
      this.mostrar(await this.servicio.subirLogotipo(this.id(), fichero));
    } catch (e) {
      this.errorLogotipo.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.subiendo.set(false);
      entrada.value = '';
    }
  }

  private mostrar(ficha: FichaEntidad): void {
    this.ficha.set(ficha);
    this.cambioEstado.controls.estado.setValue(ficha.entidad.estado);
    this.cambioEstado.controls.finPrueba.setValue(ficha.entidad.finPrueba ?? '');
  }
}
