import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { textoONulo } from '../../../shared/formulario/formulario';
import {
  CensoService,
  FichaHermano,
  MOTIVOS_BAJA,
  MotivoBaja,
  PeriodoHermano,
  fechaCorta,
  nombreCompleto,
} from './censo.service';

/** Qué está haciendo la persona en la sección. */
type Modo =
  | { tipo: 'baja' }
  | { tipo: 'reingreso' }
  | { tipo: 'anadir' }
  | { tipo: 'corregir'; periodo: PeriodoHermano }
  | { tipo: 'borrar'; periodo: PeriodoHermano };

/** Hoy en Madrid, como AAAA-MM-DD. */
export function hoyMadrid(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
}

/**
 * Altas, bajas y antigüedad de una ficha (S16): estado, antigüedad según la regla de la entidad e
 * historial de periodos. Con `CENSO:EDITAR`: dar de baja (retira el acceso), reingresar, añadir un
 * periodo antiguo, corregirlo o borrarlo. Cada acción pide confirmación en la propia sección.
 */
@Component({
  selector: 'mn-historial-hermano',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './historial-hermano.html',
  styleUrl: './historial-hermano.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HistorialHermano {
  private readonly servicio = inject(CensoService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly ficha = input.required<FichaHermano>();
  readonly puedeEditar = input(false);
  /** La ficha tras el cambio, para que la página la muestre entera (el acceso puede cambiar). */
  readonly cambiada = output<FichaHermano>();

  protected readonly motivos = MOTIVOS_BAJA;
  protected readonly fechaCorta = fechaCorta;
  protected readonly nombreCompleto = nombreCompleto;

  protected readonly modo = signal<Modo | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);

  /** Tras una baja por fallecimiento no hay reingreso. */
  protected readonly puedeReingresar = computed(
    () => this.ficha().estado === 'BAJA' && this.ficha().motivoBaja !== 'FALLECIMIENTO',
  );
  /** Periodos del más reciente al más antiguo. */
  protected readonly periodos = computed(() => [...this.ficha().periodos].reverse());

  protected readonly formulario = this.fb.group({
    fechaAlta: [''],
    fechaBaja: [''],
    motivo: ['' as MotivoBaja | ''],
    observacion: ['', [Validators.maxLength(500)]],
  });

  protected empezar(modo: Modo): void {
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
    const c = this.formulario.controls;
    this.formulario.reset();
    for (const control of Object.values(c)) control.clearValidators();
    c.observacion.setValidators([Validators.maxLength(500)]);
    switch (modo.tipo) {
      case 'baja':
        c.fechaBaja.setValue(hoyMadrid());
        c.fechaBaja.setValidators([Validators.required]);
        c.motivo.setValidators([Validators.required]);
        break;
      case 'reingreso':
        c.fechaAlta.setValue(hoyMadrid());
        c.fechaAlta.setValidators([Validators.required]);
        break;
      case 'anadir':
        c.fechaAlta.setValidators([Validators.required]);
        c.fechaBaja.setValidators([Validators.required]);
        c.motivo.setValidators([Validators.required]);
        break;
      case 'corregir': {
        const p = modo.periodo;
        c.fechaAlta.setValue(p.fechaAlta);
        c.fechaAlta.setValidators([Validators.required]);
        if (p.fechaBaja) {
          c.fechaBaja.setValue(p.fechaBaja);
          c.motivo.setValue(p.motivoBaja ?? '');
          c.observacion.setValue(p.observacionBaja ?? '');
          c.fechaBaja.setValidators([Validators.required]);
          c.motivo.setValidators([Validators.required]);
        }
        break;
      }
      case 'borrar':
        break;
    }
    for (const control of Object.values(c)) control.updateValueAndValidity();
    this.modo.set(modo);
  }

  protected cancelar(): void {
    this.modo.set(null);
    this.error.set(null);
    this.erroresCampos.set([]);
  }

  protected async confirmar(): Promise<void> {
    const modo = this.modo();
    if (!modo || this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('censo.historial.revisar');
      return;
    }
    const id = this.ficha().id;
    const v = this.formulario.getRawValue();
    const motivo = v.motivo === '' ? null : v.motivo;
    const periodo = {
      fechaAlta: v.fechaAlta,
      fechaBaja: textoONulo(v.fechaBaja),
      motivoBaja: textoONulo(v.fechaBaja) ? motivo : null,
      observacionBaja: textoONulo(v.fechaBaja) ? textoONulo(v.observacion) : null,
    };
    await this.hacer(async () => {
      switch (modo.tipo) {
        case 'baja':
          return [
            await this.servicio.darDeBaja(id, {
              fecha: textoONulo(v.fechaBaja),
              motivo: motivo as MotivoBaja,
              observacion: textoONulo(v.observacion),
            }),
            'censo.historial.baja_hecha',
          ];
        case 'reingreso':
          return [
            await this.servicio.reingresar(id, textoONulo(v.fechaAlta)),
            'censo.historial.reingreso_hecho',
          ];
        case 'anadir':
          return [await this.servicio.anadirPeriodo(id, periodo), 'censo.historial.guardado'];
        case 'corregir':
          return [
            await this.servicio.corregirPeriodo(id, modo.periodo.id, periodo),
            'censo.historial.guardado',
          ];
        case 'borrar':
          return [
            await this.servicio.borrarPeriodo(id, modo.periodo.id),
            'censo.historial.borrado',
          ];
      }
    });
  }

  /** Mensaje de error de un campo del formulario. */
  protected errorDe(nombre: keyof typeof this.formulario.controls): string | null {
    const control = this.formulario.controls[nombre];
    if (!control.touched || !control.errors) return null;
    return control.errors['required']
      ? 'plataforma.entidades.error.obligatorio'
      : 'plataforma.entidades.error.formato';
  }

  private async hacer(accion: () => Promise<[FichaHermano, string]>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    this.erroresCampos.set([]);
    try {
      const [ficha, aviso] = await accion();
      this.modo.set(null);
      this.aviso.set(aviso);
      this.cambiada.emit(ficha);
    } catch (e) {
      if (esErrorApi(e)) {
        this.error.set(e.codigo === 'validacion' ? 'censo.historial.revisar' : e.clave);
        this.erroresCampos.set(e.campos);
      } else {
        this.error.set('errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }
}
