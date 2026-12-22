import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { hoyMadrid } from '../tesoreria/cobro-form';
import { euros } from '../tesoreria/tesoreria.service';
import {
  DonativosService,
  GeneracionModelo182,
  RevisionModelo182,
  TipoDeclaracion182,
} from './donativos.service';
import { NavegacionDonativos } from './navegacion';

/** Primer año con los porcentajes de deducción vigentes (RDL 6/2023). */
export const PRIMER_ANIO_182 = 2024;

/** Años que se pueden declarar: del actual hacia atrás hasta 2024. */
export function aniosModelo182(hoy: string = hoyMadrid()): number[] {
  const actual = Number(hoy.slice(0, 4));
  return Array.from({ length: Math.max(1, actual - PRIMER_ANIO_182 + 1) }, (_, i) => actual - i);
}

const JUSTIFICANTE = /^182[0-9]{10}$/;

/** Fecha y hora en Madrid («15/01/2026 10:30»). */
export function fechaHoraMadrid(iso: string): string {
  return new Intl.DateTimeFormat('es-ES', {
    timeZone: 'Europe/Madrid',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(iso));
}

/** Modelo 182 (S42): revisión previa y fichero para la Sede de la Agencia Tributaria. */
@Component({
  selector: 'mn-modelo-182',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NavegacionDonativos,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './modelo-182.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './donativos.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Modelo182Pagina implements OnInit {
  private readonly servicio = inject(DonativosService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fechaHora = fechaHoraMadrid;
  protected readonly anios = aniosModelo182();
  protected readonly anio = signal(this.anios.length > 1 ? this.anios[1] : this.anios[0]);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly revision = signal<RevisionModelo182 | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DONATIVOS:EDITAR');
  });

  protected readonly formulario = new FormGroup({
    justificante: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(JUSTIFICANTE)],
    }),
    tipo: new FormControl<TipoDeclaracion182>('ORDINARIA', { nonNullable: true }),
    justificanteAnterior: new FormControl('', {
      nonNullable: true,
      validators: [Validators.pattern(JUSTIFICANTE)],
    }),
  });

  protected readonly tipos: readonly TipoDeclaracion182[] = ['ORDINARIA', 'SUSTITUTIVA'];

  /** Error de un campo de justificante, para `<mat-error>` (E10). */
  protected errorJustificante(control: AbstractControl): string | null {
    if (control.hasError('required')) return 'formulario.error.obligatorio';
    if (control.hasError('pattern')) return 'donativos.modelo182.justificante_no_valido';
    return null;
  }

  /** Rellena el formulario con un fichero del historial: para generarlo otra vez si se perdió sin presentarlo. */
  protected repetir(g: GeneracionModelo182): void {
    this.formulario.reset({
      justificante: g.justificante,
      tipo: g.tipo,
      justificanteAnterior: g.justificanteAnterior ?? '',
    });
    this.aviso.set(null);
    this.error.set(null);
    enfocarPorId('m182-generar');
  }

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  private cargaActual = 0;

  /** En silencio, recarga sin pasar por el estado de carga (tras generar el fichero). */
  protected async cargar(silencioso = false): Promise<void> {
    const carga = ++this.cargaActual;
    if (!silencioso) this.estado.set('cargando');
    try {
      const revision = await this.servicio.revisionModelo182(this.anio());
      if (carga !== this.cargaActual) return;
      this.revision.set(revision);
      const sustitutiva = revision.historial.length > 0;
      this.formulario.reset({
        justificante: revision.justificantePropuesto,
        tipo: sustitutiva ? 'SUSTITUTIVA' : 'ORDINARIA',
        justificanteAnterior: sustitutiva ? revision.historial[0].justificante : '',
      });
      this.estado.set(revision.declarados.length ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected elegirAnio(valor: string): void {
    this.anio.set(Number(valor));
    this.error.set(null);
    this.aviso.set(null);
    void this.cargar();
  }

  protected esSustitutiva(): boolean {
    return this.formulario.controls.tipo.value === 'SUSTITUTIVA';
  }

  protected async generar(): Promise<void> {
    if (this.ocupado()) return;
    const v = this.formulario.getRawValue();
    const sustitutiva = v.tipo === 'SUSTITUTIVA';
    if (this.formulario.invalid || (sustitutiva && !JUSTIFICANTE.test(v.justificanteAnterior))) {
      this.formulario.markAllAsTouched();
      this.error.set('donativos.modelo182.justificante_no_valido');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await this.servicio.generarModelo182(this.anio(), {
        justificante: v.justificante,
        tipo: v.tipo,
        justificanteAnterior: sustitutiva ? v.justificanteAnterior : null,
      });
      this.aviso.set('donativos.modelo182.generado');
      enfocarPorId('m182-aviso');
      await this.cargar(true);
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
