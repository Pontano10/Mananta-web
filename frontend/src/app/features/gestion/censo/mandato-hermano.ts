import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { aplicarErroresServidor, textoONulo } from '../../../shared/formulario/formulario';
import {
  CensoService,
  FichaHermano,
  MOTIVOS_CANCELACION,
  MandatoSepa,
  MotivoCancelacionMandato,
  fechaCorta,
} from './censo.service';
import { hoyMadrid } from './historial-hermano';

/** Referencia de mandato: hasta 35 caracteres del juego que acepta cualquier banco, sin espacios. */
export const PATRON_REFERENCIA = /^(?!\/)(?!.*\/\/)(?!.*\/$)[A-Za-z0-9/?:().,'+-]{1,35}$/;

type Modo = 'nuevo' | 'corregir' | 'cancelar';

/**
 * Mandato SEPA de la ficha (S17), esquema CORE: el vigente, el historial y, con `CENSO:EDITAR`,
 * registrar uno (se propone una referencia libre), corregir la referencia o la fecha mientras no se
 * haya usado y cancelarlo con motivo. Solo quien tiene cuenta y está de alta puede registrar uno.
 */
@Component({
  selector: 'mn-mandato-hermano',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './mandato-hermano.html',
  styleUrl: './historial-hermano.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MandatoHermano {
  private readonly servicio = inject(CensoService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly ficha = input.required<FichaHermano>();
  readonly puedeEditar = input(false);
  /** Avisa tras registrar, corregir o cancelar, para recargar los avisos de la ficha. */
  readonly cambiado = output<void>();

  protected readonly fechaCorta = fechaCorta;
  protected readonly motivos = MOTIVOS_CANCELACION;

  protected readonly mandatos = signal<MandatoSepa[]>([]);
  protected readonly vigente = computed(
    () => this.mandatos().find((m) => m.estado === 'VIGENTE') ?? null,
  );
  protected readonly anteriores = computed(() =>
    this.mandatos().filter((m) => m.estado !== 'VIGENTE'),
  );
  protected readonly puedeRegistrar = computed(
    () => !this.vigente() && this.ficha().estado === 'ACTIVO' && !!this.ficha().ibanFinal,
  );

  protected readonly modo = signal<Modo | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);

  protected readonly formulario = this.fb.group({
    referencia: ['', [Validators.required, Validators.pattern(PATRON_REFERENCIA)]],
    fechaFirma: ['', [Validators.required]],
    observacion: ['', [Validators.maxLength(500)]],
  });
  protected readonly cancelacion = this.fb.group({
    motivo: ['' as MotivoCancelacionMandato | '', [Validators.required]],
    observacion: ['', [Validators.maxLength(500)]],
  });

  constructor() {
    // Cada vez que cambia la ficha (p. ej. tras una baja, que cancela el mandato) se recarga la lista.
    effect(() => {
      const ficha = this.ficha();
      untracked(() => void this.cargar(ficha.id));
    });
  }

  protected async empezar(modo: Modo): Promise<void> {
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
    if (modo === 'cancelar') {
      this.cancelacion.reset();
    } else if (modo === 'corregir') {
      const m = this.vigente();
      if (!m) return;
      this.formulario.reset({
        referencia: m.referencia,
        fechaFirma: m.fechaFirma,
        observacion: m.observacion ?? '',
      });
    } else {
      this.formulario.reset({ referencia: '', fechaFirma: hoyMadrid(), observacion: '' });
      try {
        this.formulario.controls.referencia.setValue(
          await this.servicio.referenciaSugerida(this.ficha().id),
        );
      } catch {
        // Sin propuesta se escribe a mano.
      }
    }
    this.modo.set(modo);
  }

  protected cerrar(): void {
    this.modo.set(null);
  }

  protected async guardar(): Promise<void> {
    const modo = this.modo();
    if (!modo || this.ocupado()) return;
    const form = modo === 'cancelar' ? this.cancelacion : this.formulario;
    if (form.invalid) {
      form.markAllAsTouched();
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    this.erroresCampos.set([]);
    try {
      const id = this.ficha().id;
      if (modo === 'cancelar') {
        const v = this.cancelacion.getRawValue();
        await this.servicio.cancelarMandato(
          id,
          this.vigente()!.id,
          v.motivo as MotivoCancelacionMandato,
          textoONulo(v.observacion),
        );
        this.aviso.set('censo.mandato.cancelado');
      } else {
        const v = this.formulario.getRawValue();
        const datos = {
          referencia: v.referencia.trim().toUpperCase(),
          fechaFirma: v.fechaFirma,
          observacion: textoONulo(v.observacion),
        };
        if (modo === 'nuevo') {
          await this.servicio.crearMandato(id, datos);
          this.aviso.set('censo.mandato.registrado');
        } else {
          await this.servicio.corregirMandato(id, this.vigente()!.id, datos);
          this.aviso.set('censo.mandato.corregido');
        }
      }
      this.modo.set(null);
      await this.cargar(id);
      this.cambiado.emit();
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'validacion') {
        const controles = this.formulario.controls as Record<string, AbstractControl>;
        this.erroresCampos.set(aplicarErroresServidor(e.campos, (n) => controles[n] ?? null));
        this.error.set('censo.mandato.revisar');
      } else {
        this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  protected errorReferencia(): string | null {
    const c = this.formulario.controls.referencia;
    if (!c.touched || !c.errors) return null;
    if (c.errors['servidor']) return null;
    if (c.errors['required']) return 'plataforma.entidades.error.obligatorio';
    return 'censo.mandato.error_referencia';
  }

  protected errorServidor(nombre: 'referencia' | 'fechaFirma'): string | null {
    const valor = this.formulario.controls[nombre].errors?.['servidor'];
    return typeof valor === 'string' ? valor : null;
  }

  private async cargar(id: string): Promise<void> {
    try {
      this.mandatos.set(await this.servicio.mandatos(id));
    } catch {
      this.mandatos.set([]);
    }
  }
}
