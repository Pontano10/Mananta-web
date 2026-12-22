import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { CobrosService, MandatosEntidad, fechaCorta } from './cobros.service';
import { CuotasLista } from './cuotas-lista';

/**
 * Bloque «Domiciliación y cuotas» de la ficha de una entidad (S39): su mandato con Mananta (registrar, cancelar,
 * historial) y sus cuotas mensuales con sus acciones.
 */
import { errorDe } from '../../../shared/formulario/formulario';
@Component({
  selector: 'mn-domiciliacion-entidad',
  imports: [
    CuotasLista,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './domiciliacion-entidad.html',
  styleUrls: ['../entidades/entidades.scss', '../planes/planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomiciliacionEntidadBloque implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(CobrosService);

  readonly entidad = input.required<string>();

  protected readonly mandatos = signal<MandatosEntidad | null>(null);
  protected readonly cancelando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly alta = new FormGroup({
    titular: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(70)],
    }),
    iban: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(50)],
    }),
    referencia: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(35)],
    }),
    fechaFirma: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
  });
  protected readonly cancelacion = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.error.set(null);
    try {
      this.mostrar(await this.servicio.mandatos(this.entidad()));
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected async registrar(): Promise<void> {
    if (this.ocupado()) return;
    if (this.alta.invalid) {
      this.alta.markAllAsTouched();
      return;
    }
    const v = this.alta.getRawValue();
    await this.hacer(async () => {
      await this.servicio.crearMandato(this.entidad(), {
        titular: v.titular.trim(),
        iban: v.iban.trim(),
        referencia: v.referencia.trim(),
        fechaFirma: v.fechaFirma,
      });
      this.mostrar(await this.servicio.mandatos(this.entidad()));
      this.aviso.set('plataforma.cobros.mandato.registrado');
    });
  }

  protected async cancelar(): Promise<void> {
    const vigente = this.mandatos()?.vigente;
    if (!vigente || this.ocupado()) return;
    if (this.cancelacion.invalid) {
      this.cancelacion.markAllAsTouched();
      return;
    }
    await this.hacer(async () => {
      await this.servicio.cancelarMandato(
        this.entidad(),
        vigente.id,
        this.cancelacion.getRawValue().motivo.trim(),
      );
      this.cancelando.set(false);
      this.mostrar(await this.servicio.mandatos(this.entidad()));
      this.aviso.set('plataforma.cobros.mandato.cancelado');
    });
  }

  private mostrar(m: MandatosEntidad): void {
    this.mandatos.set(m);
    this.alta.reset({
      titular: m.titularSugerido,
      iban: '',
      referencia: m.referenciaSugerida,
      fechaFirma: '',
    });
    this.cancelacion.reset();
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await accion();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
