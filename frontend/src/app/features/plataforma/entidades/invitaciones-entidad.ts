import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora, Invitacion, InvitacionesService } from './invitaciones.service';
import { textoONulo } from '../../../shared/formulario/formulario';

/** Correo válido sin tener en cuenta los espacios de los lados (al pegarlo suelen colarse). */
export function correoValido(control: AbstractControl<string>): ValidationErrors | null {
  const valor = (control.value ?? '').trim();
  return valor === '' ? null : Validators.email({ value: valor } as AbstractControl);
}

/**
 * Invitar al Administrador de una entidad y ver sus invitaciones (S09). auth-server envía el correo; al
 * entrar con ese correo verificado, la persona queda como Administrador de la entidad.
 */
@Component({
  selector: 'mn-invitaciones-entidad',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './invitaciones-entidad.html',
  styleUrl: './entidades.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InvitacionesEntidad implements OnInit {
  private readonly servicio = inject(InvitacionesService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly entidad = input.required<string>();

  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly invitaciones = signal<Invitacion[]>([]);

  protected readonly formulario = this.fb.group({
    email: ['', [Validators.required, correoValido, Validators.maxLength(254)]],
    nombre: ['', [Validators.maxLength(200)]],
  });
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  /** Invitación pendiente de confirmar su anulación. */
  protected readonly anulando = signal<string | null>(null);
  /** Invitación con una acción en curso (reenviar o anular). */
  protected readonly ocupada = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.servicio.listar(this.entidad());
      this.invitaciones.set(lista);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected async invitar(): Promise<void> {
    if (this.enviando()) return;
    this.error.set(null);
    this.aviso.set(null);
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('plataforma.invitaciones.revisar');
      return;
    }
    const valor = this.formulario.getRawValue();
    this.enviando.set(true);
    try {
      const invitacion = await this.servicio.invitarAdministrador(this.entidad(), {
        email: valor.email.trim(),
        nombre: textoONulo(valor.nombre),
      });
      this.formulario.reset();
      this.aviso.set(this.avisoDe(invitacion));
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.enviando.set(false);
    }
  }

  protected async reenviar(invitacion: Invitacion): Promise<void> {
    await this.accion(invitacion, async () => {
      const nueva = await this.servicio.reenviar(this.entidad(), invitacion.id);
      this.aviso.set(this.avisoDe(nueva));
    });
  }

  protected pedirAnular(invitacion: Invitacion): void {
    this.anulando.set(invitacion.id);
  }

  protected cancelarAnular(): void {
    this.anulando.set(null);
  }

  protected async anular(invitacion: Invitacion): Promise<void> {
    await this.accion(invitacion, async () => {
      await this.servicio.anular(this.entidad(), invitacion.id);
      this.aviso.set('plataforma.invitaciones.anulada');
    });
  }

  protected sePuedeReenviar(invitacion: Invitacion): boolean {
    return invitacion.estado === 'PENDIENTE' || invitacion.estado === 'CADUCADO';
  }

  private async accion(invitacion: Invitacion, hacer: () => Promise<void>): Promise<void> {
    if (this.ocupada()) return;
    this.error.set(null);
    this.aviso.set(null);
    this.ocupada.set(invitacion.id);
    try {
      await hacer();
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.anulando.set(null);
      this.ocupada.set(null);
    }
  }

  private avisoDe(invitacion: Invitacion): string {
    switch (invitacion.envio) {
      case 'ENVIADA':
        return 'plataforma.invitaciones.enviada';
      case 'FALLIDA':
        return 'plataforma.invitaciones.fallida';
      default:
        return 'plataforma.invitaciones.en_cola';
    }
  }
}
