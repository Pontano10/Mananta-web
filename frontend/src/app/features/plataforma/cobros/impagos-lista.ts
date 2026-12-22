import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CobrosService, ImpagoEntidad, euros, fechaCorta } from './cobros.service';

/**
 * Impagos de las entidades (S40): días de gracia y de aviso, entidades con cuotas devueltas sin cobrar y la
 * suspensión total, que decide el SuperAdmin. La entidad se reactiva sola al pagar.
 */
import { errorDe } from '../../../shared/formulario/formulario';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
@Component({
  selector: 'mn-impagos-lista',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './impagos-lista.html',
  styleUrls: ['../entidades/entidades.scss', '../planes/planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ImpagosLista implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(CobrosService);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly impagos = signal<ImpagoEntidad[]>([]);
  protected readonly abierto = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly configuracion = new FormGroup({
    diasGracia: new FormControl(30, {
      nonNullable: true,
      validators: [Validators.required, Validators.min(1), Validators.max(180)],
    }),
    diasAviso: new FormControl(7, {
      nonNullable: true,
      validators: [Validators.required, Validators.min(0), Validators.max(30)],
    }),
  });
  protected readonly suspension = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });
  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    void this.cargarConfiguracion();
    void this.cargar();
  }

  async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.servicio.impagos();
      this.impagos.set(lista);
      this.estado.set(lista.length === 0 ? 'vacio' : 'listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async cargarConfiguracion(): Promise<void> {
    try {
      this.configuracion.reset(await this.servicio.configuracionImpagos());
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected async guardarConfiguracion(): Promise<void> {
    if (this.ocupado()) return;
    if (this.configuracion.invalid) {
      this.configuracion.markAllAsTouched();
      this.error.set('plataforma.cobros.impagos.dias_invalidos');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      const v = this.configuracion.getRawValue();
      this.configuracion.reset(
        await this.servicio.guardarConfiguracionImpagos({
          diasGracia: Number(v.diasGracia),
          diasAviso: Number(v.diasAviso),
        }),
      );
      this.aviso.set('plataforma.cobros.impagos.guardado');
      void this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected suspendible(i: ImpagoEntidad): boolean {
    return i.estadoEntidad !== 'SUSPENDIDA';
  }

  protected abrir(i: ImpagoEntidad): void {
    this.suspension.reset({ motivo: '' });
    this.error.set(null);
    this.aviso.set(null);
    this.abierto.set(i.id);
  }

  protected cerrar(): void {
    const id = this.abierto();
    this.abierto.set(null);
    if (id) enfocarPorId('suspender-' + id);
  }

  protected async suspender(i: ImpagoEntidad): Promise<void> {
    if (this.ocupado()) return;
    const motivo = this.suspension.getRawValue().motivo.trim();
    if (!motivo) {
      // El formulario ya es la confirmación (E9): sin un segundo aviso del navegador.
      this.suspension.controls.motivo.setErrors({ required: true });
      this.suspension.controls.motivo.markAsTouched();
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const nuevo = await this.servicio.suspender(i.id, motivo);
      this.impagos.update((lista) => lista.map((x) => (x.id === nuevo.id ? nuevo : x)));
      this.abierto.set(null);
      this.aviso.set('plataforma.cobros.impagos.suspendida_ok');
      enfocarPorId('aviso-impagos');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
