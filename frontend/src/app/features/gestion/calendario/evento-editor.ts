import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { TerminoPipe, TerminologiaService } from '../../../core/terminologia/terminologia';
import {
  Evento,
  TipoActo,
  VisibilidadEvento,
  esDia,
  hora,
  hoyEnMadrid,
} from '../../../shared/calendario/calendario';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CalendarioService, DatosEvento } from './calendario.service';

type Confirmacion = 'cancelar' | 'borrar' | null;

/**
 * Crear, cambiar, cancelar y borrar un evento del calendario (S22). Sin `id` es un evento nuevo, con
 * el día de `?fecha=` si viene. Quien solo tiene `CALENDARIO:VER` lo ve sin poder cambiarlo.
 */
@Component({
  selector: 'mn-evento-editor',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
    TerminoPipe,
    TranslatePipe,
  ],
  templateUrl: './evento-editor.html',
  styleUrl: './calendario.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EventoEditorPagina implements OnInit {
  private readonly servicio = inject(CalendarioService);
  private readonly sesion = inject(SesionService);
  private readonly terminologia = inject(TerminologiaService);
  private readonly router = inject(Router);

  /** Parámetro de la ruta; sin él, evento nuevo. */
  readonly id = input<string>();
  /** Día propuesto para un evento nuevo (`?fecha=`). */
  readonly fecha = input<string>();

  protected readonly estado = signal<Estado>('cargando');
  protected readonly evento = signal<Evento | null>(null);
  protected readonly tipos = signal<TipoActo[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly confirmar = signal<Confirmacion>(null);

  protected readonly esNuevo = computed(() => !this.id());
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CALENDARIO:EDITAR') && !this.deConvocatoria();
  });
  /** Evento creado por una convocatoria (S24): se cambia desde Secretaría. */
  protected readonly deConvocatoria = computed(() => this.evento()?.origen === 'CONVOCATORIA');
  /** Día al que vuelve el enlace «Volver al calendario». */
  protected readonly diaVuelta = computed(
    () => this.evento()?.fechaInicio ?? (esDia(this.fecha()) ? this.fecha() : hoyEnMadrid()),
  );

  protected readonly formulario = inject(FormBuilder).nonNullable.group({
    titulo: ['', [Validators.required, Validators.maxLength(150)]],
    tipoActoId: [''],
    todoElDia: [false],
    fechaInicio: ['', [Validators.required]],
    horaInicio: [''],
    fechaFin: [''],
    horaFin: [''],
    lugar: ['', [Validators.maxLength(200)]],
    descripcion: ['', [Validators.maxLength(2000)]],
    visibilidad: ['TODOS' as VisibilidadEvento],
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const id = this.id();
      const [evento, tipos] = await Promise.all([
        id ? this.servicio.detalle(id) : Promise.resolve(null),
        this.servicio.tiposActo(),
      ]);
      this.tipos.set(tipos);
      if (evento) {
        this.rellenar(evento);
      } else {
        const dia = this.fecha();
        this.formulario.controls.fechaInicio.setValue(esDia(dia) ? dia : hoyEnMadrid());
      }
      if (!this.puedeEditar()) this.formulario.disable();
      if (evento && (history.state as Record<string, unknown> | null)?.['eventoGuardado']) {
        this.aviso.set('calendario.guardado');
      }
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected errorServidor(campo: string): string | null {
    return this.erroresCampos().find((c) => c.campo === campo)?.mensaje ?? null;
  }

  /** Rellena el lugar con la sede de la entidad («Cuartel», «Casa hermandad» o su nombre propio). */
  protected enLaSede(): void {
    this.formulario.controls.lugar.setValue(this.terminologia.texto('sede', { mayuscula: true }));
    this.formulario.markAsDirty();
  }

  protected async guardar(): Promise<void> {
    if (this.ocupado()) return;
    this.limpiarMensajes();
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return;
    }
    this.ocupado.set(true);
    try {
      const id = this.id();
      const datos = this.datos();
      const guardado = id
        ? await this.servicio.guardar(id, datos)
        : await this.servicio.crear(datos);
      this.rellenar(guardado);
      this.aviso.set('calendario.guardado');
      if (!id) {
        // La página del evento es otra instancia: le pasamos el aviso por el estado del historial.
        await this.router.navigate(['/gestion/calendario', guardado.id], {
          replaceUrl: true,
          state: { eventoGuardado: true },
        });
      }
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async cancelarEvento(): Promise<void> {
    await this.accion((id) => this.servicio.cancelar(id), 'calendario.cancelado_ok');
  }

  protected async reactivar(): Promise<void> {
    await this.accion((id) => this.servicio.reactivar(id), 'calendario.reactivado');
  }

  protected async borrar(): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      await this.servicio.borrar(id);
      await this.router.navigate(['/gestion/calendario'], {
        queryParams: { fecha: this.diaVuelta() },
      });
    } catch (e) {
      this.confirmar.set(null);
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  private async accion(llamada: (id: string) => Promise<Evento>, mensaje: string): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      this.rellenar(await llamada(id));
      this.aviso.set(mensaje);
    } catch (e) {
      this.mostrarError(e);
      if (esErrorApi(e) && e.codigo === 'estado_no_valido') await this.cargar();
    } finally {
      this.confirmar.set(null);
      this.ocupado.set(false);
    }
  }

  private datos(): DatosEvento {
    const v = this.formulario.getRawValue();
    return {
      titulo: v.titulo.trim(),
      tipoActoId: v.tipoActoId || null,
      fechaInicio: v.fechaInicio,
      horaInicio: v.todoElDia ? null : v.horaInicio || null,
      fechaFin: v.fechaFin || null,
      horaFin: v.todoElDia ? null : v.horaFin || null,
      todoElDia: v.todoElDia,
      lugar: v.lugar.trim() || null,
      descripcion: v.descripcion.trim() || null,
      visibilidad: v.visibilidad,
    };
  }

  private rellenar(evento: Evento): void {
    this.evento.set(evento);
    this.formulario.reset({
      titulo: evento.titulo,
      tipoActoId: evento.tipoActo?.id ?? '',
      todoElDia: evento.todoElDia,
      fechaInicio: evento.fechaInicio,
      horaInicio: hora(evento.horaInicio),
      fechaFin: evento.fechaFin !== evento.fechaInicio ? evento.fechaFin : '',
      horaFin: hora(evento.horaFin),
      lugar: evento.lugar ?? '',
      descripcion: evento.descripcion ?? '',
      visibilidad: evento.visibilidad,
    });
    if (!this.puedeEditar()) this.formulario.disable();
  }

  private limpiarMensajes(): void {
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
  }

  private mostrarError(e: unknown): void {
    this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    this.erroresCampos.set(esErrorApi(e) ? e.campos : []);
  }
}
