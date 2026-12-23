import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { fechaHora } from '../../plataforma/entidades/invitaciones.service';
import { CensoService, FichaHermano, SupresionPrevia, fechaCorta } from './censo.service';

/**
 * Protección de datos de la ficha (S44): descargar todos sus datos para entregárselos (RGPD arts. 15 y 20) y, de
 * una ficha de baja, suprimirlos (art. 17). Antes de suprimir se comprueba qué lo impide y se explica qué se borra,
 * qué se conserva bloqueado y hasta cuándo; hay que escribir el número del hermano para confirmar.
 */
@Component({
  selector: 'mn-proteccion-datos-hermano',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './proteccion-datos-hermano.html',
  styleUrl: './historial-hermano.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProteccionDatosHermano {
  private readonly servicio = inject(CensoService);

  readonly ficha = input.required<FichaHermano>();
  /** `CENSO:EDITAR`: puede descargar sus datos. */
  readonly puedeEditar = input(false);
  /** `CENSO:EDITAR` y `CONFIGURACION:EDITAR` (de inicio, solo el Administrador): puede suprimirlos. */
  readonly puedeSuprimir = input(false);
  /** Avisa con la ficha ya suprimida. */
  readonly suprimida = output<FichaHermano>();

  protected readonly fechaCorta = fechaCorta;
  protected readonly fechaHora = fechaHora;

  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly previa = signal<SupresionPrevia | null>(null);
  protected readonly confirmacion = new FormGroup({
    numero: new FormControl<number | null>(null, Validators.required),
  });

  protected readonly ofreceSuprimir = computed(
    () => this.puedeSuprimir() && this.ficha().estado === 'BAJA' && !this.ficha().supresion,
  );

  protected async descargar(): Promise<void> {
    if (this.ocupado()) return;
    this.limpiar();
    this.ocupado.set(true);
    try {
      await this.servicio.exportarDatos(this.ficha().id);
      this.aviso.set('censo.proteccion.descargado');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async empezarSupresion(): Promise<void> {
    if (this.ocupado()) return;
    this.limpiar();
    this.ocupado.set(true);
    try {
      this.previa.set(await this.servicio.comprobarSupresion(this.ficha().id));
      this.confirmacion.reset();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected cancelar(): void {
    this.previa.set(null);
    this.limpiar();
  }

  protected async suprimir(): Promise<void> {
    if (this.ocupado()) return;
    this.error.set(null);
    const numero = this.confirmacion.controls.numero.value;
    if (numero === null || Number(numero) !== this.ficha().numero) {
      this.confirmacion.markAllAsTouched();
      this.error.set('censo.proteccion.numero_no_coincide');
      return;
    }
    this.ocupado.set(true);
    try {
      const ficha = await this.servicio.suprimirDatos(this.ficha().id, Number(numero));
      this.previa.set(null);
      this.aviso.set('censo.proteccion.suprimidos');
      this.suprimida.emit(ficha);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  private limpiar(): void {
    this.error.set(null);
    this.aviso.set(null);
  }
}
