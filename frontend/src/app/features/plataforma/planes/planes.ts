import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { textoONulo, errorDe } from '../../../shared/formulario/formulario';
import { TramosPlan } from '../../../shared/tramos-plan/tramos-plan';
import { NavegacionPlataforma } from '../navegacion-plataforma';
import { FormularioPlan, Plan, PlanesService, TramoPlan, importeDeTexto } from './planes.service';

const MAX_TRAMOS = 20;

type FilaTramo = FormGroup<{
  hasta: FormControl<string>;
  importe: FormControl<string>;
}>;

/** Clave de error del formulario de plan, o `null` si los tramos son válidos. */
export function errorTramos(filas: { hasta: string; importe: string }[]): string | null {
  let anterior = 0;
  for (let i = 0; i < filas.length; i++) {
    if (importeDeTexto(filas[i].importe) === null) return 'plataforma.planes.error.importe';
    if (i === filas.length - 1) break;
    const hasta = Number(filas[i].hasta.trim());
    if (!/^\d+$/.test(filas[i].hasta.trim()) || hasta < 1) return 'plataforma.planes.error.hasta';
    if (hasta <= anterior) return 'plataforma.planes.error.creciente';
    anterior = hasta;
  }
  return null;
}

/**
 * Planes de Mananta (S38): tramos por número de hermanos activos, plan por defecto de las altas nuevas y días de
 * prueba. Solo SuperAdmin.
 */
@Component({
  selector: 'mn-planes',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    NavegacionPlataforma,
    ReactiveFormsModule,
    TramosPlan,
    TranslatePipe,
  ],
  templateUrl: './planes.html',
  styleUrls: ['../entidades/entidades.scss', './planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlanesPagina implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(PlanesService);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly planes = signal<Plan[]>([]);

  protected readonly configuracion = new FormGroup({
    diasPrueba: new FormControl(30, {
      nonNullable: true,
      validators: [Validators.required, Validators.min(1), Validators.max(365)],
    }),
    planPorDefectoId: new FormControl<string | null>(null),
  });
  protected readonly guardandoConfiguracion = signal(false);
  protected readonly avisoConfiguracion = signal<string | null>(null);
  protected readonly errorConfiguracion = signal<string | null>(null);

  /** Plan en edición: `'nuevo'`, el id de uno existente o `null` si no se edita ninguno. */
  protected readonly editando = signal<string | null>(null);
  protected readonly formulario = new FormGroup({
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(80)],
    }),
    descripcion: new FormControl('', { nonNullable: true, validators: Validators.maxLength(500) }),
    tramos: new FormArray<FilaTramo>([]),
  });
  protected readonly guardando = signal(false);
  protected readonly errorPlan = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  /** Plan pendiente de confirmar su borrado. */
  protected readonly borrando = signal<string | null>(null);
  protected readonly errorBorrado = signal<string | null>(null);

  protected readonly maxTramos = MAX_TRAMOS;

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [planes, configuracion] = await Promise.all([
        this.servicio.listar(),
        this.servicio.configuracion(),
      ]);
      this.planes.set(planes);
      this.configuracion.setValue({
        diasPrueba: configuracion.diasPrueba,
        planPorDefectoId: configuracion.planPorDefectoId,
      });
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async guardarConfiguracion(): Promise<void> {
    if (this.guardandoConfiguracion()) return;
    this.avisoConfiguracion.set(null);
    this.errorConfiguracion.set(null);
    if (this.configuracion.invalid) {
      this.configuracion.markAllAsTouched();
      this.errorConfiguracion.set('plataforma.planes.error.dias');
      return;
    }
    this.guardandoConfiguracion.set(true);
    try {
      const guardada = await this.servicio.configurar(this.configuracion.getRawValue());
      this.configuracion.setValue(guardada);
      this.planes.set(await this.servicio.listar());
      this.avisoConfiguracion.set('plataforma.planes.configuracion_guardada');
    } catch (e) {
      this.errorConfiguracion.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.guardandoConfiguracion.set(false);
    }
  }

  protected nuevo(): void {
    this.editar(null);
  }

  protected editar(plan: Plan | null): void {
    this.errorPlan.set(null);
    this.aviso.set(null);
    this.borrando.set(null);
    this.formulario.controls.tramos.clear();
    const tramos: TramoPlan[] = plan?.tramos ?? [{ hastaHermanos: null, importe: 0 }];
    for (const t of tramos) this.formulario.controls.tramos.push(this.fila(t));
    this.formulario.controls.nombre.setValue(plan?.nombre ?? '');
    this.formulario.controls.descripcion.setValue(plan?.descripcion ?? '');
    this.formulario.markAsUntouched();
    this.editando.set(plan?.id ?? 'nuevo');
  }

  protected cancelar(): void {
    this.editando.set(null);
    this.errorPlan.set(null);
  }

  /** Añade un tramo antes del último (el último siempre es «sin límite»). */
  protected anadirTramo(): void {
    const filas = this.formulario.controls.tramos;
    if (filas.length >= MAX_TRAMOS) return;
    filas.insert(filas.length - 1, this.fila({ hastaHermanos: null, importe: 0 }));
  }

  protected quitarTramo(indice: number): void {
    const filas = this.formulario.controls.tramos;
    if (filas.length <= 1 || indice >= filas.length - 1) return;
    filas.removeAt(indice);
  }

  protected async guardar(): Promise<void> {
    if (this.guardando()) return;
    this.errorPlan.set(null);
    const valor = this.formulario.getRawValue();
    if (this.formulario.controls.nombre.invalid) {
      this.formulario.markAllAsTouched();
      this.errorPlan.set('plataforma.planes.error.nombre');
      return;
    }
    const error = errorTramos(valor.tramos);
    if (error) {
      this.errorPlan.set(error);
      return;
    }
    const plan: FormularioPlan = {
      nombre: valor.nombre.trim(),
      descripcion: textoONulo(valor.descripcion),
      tramos: valor.tramos.map((f, i) => ({
        hastaHermanos: i === valor.tramos.length - 1 ? null : Number(f.hasta.trim()),
        importe: importeDeTexto(f.importe) ?? 0,
      })),
    };
    this.guardando.set(true);
    try {
      const id = this.editando();
      if (id && id !== 'nuevo') {
        await this.servicio.modificar(id, plan);
      } else {
        await this.servicio.crear(plan);
      }
      this.planes.set(await this.servicio.listar());
      this.editando.set(null);
      this.aviso.set('plataforma.planes.guardado');
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'nombre_repetido') {
        this.errorPlan.set('plataforma.planes.error.nombre_repetido');
      } else {
        this.errorPlan.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      }
    } finally {
      this.guardando.set(false);
    }
  }

  protected pedirBorrado(plan: Plan): void {
    this.errorBorrado.set(null);
    this.aviso.set(null);
    this.borrando.set(plan.id);
  }

  protected cancelarBorrado(): void {
    this.borrando.set(null);
  }

  protected async borrar(plan: Plan): Promise<void> {
    this.errorBorrado.set(null);
    try {
      await this.servicio.borrar(plan.id);
      this.borrando.set(null);
      this.planes.set(await this.servicio.listar());
      this.aviso.set('plataforma.planes.borrado');
    } catch (e) {
      this.errorBorrado.set(
        esErrorApi(e) && e.codigo === 'en_uso'
          ? 'plataforma.planes.error.en_uso'
          : esErrorApi(e)
            ? e.clave
            : 'errores.desconocido',
      );
    }
  }

  private fila(tramo: TramoPlan): FilaTramo {
    return new FormGroup({
      hasta: new FormControl(tramo.hastaHermanos === null ? '' : String(tramo.hastaHermanos), {
        nonNullable: true,
      }),
      importe: new FormControl(tramo.importe.toFixed(2).replace('.', ','), { nonNullable: true }),
    });
  }
}
