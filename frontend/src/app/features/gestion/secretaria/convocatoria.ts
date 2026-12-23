import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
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
import { TipoActo } from '../../../shared/calendario/calendario';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora } from '../../portal/portal.service';
import { HermanoDestinatario, PerfilDestinatario, nombreHermano } from '../tablon/tablon.service';
import { ActasService } from './actas.service';
import {
  AlcanceConvocatoria,
  ConvocatoriaDetalle,
  ConvocatoriasService,
  DatosConvocatoria,
  DestinoConvocatoria,
  ResultadoEnvio,
  fechaLarga,
  hora,
} from './convocatorias.service';

type Confirmacion = 'convocar' | 'reenviar' | 'cambio' | 'cancelar' | 'borrar' | null;

/** Máximo de puntos del orden del día (lo comprueba también el servidor). */
export const MAX_PUNTOS = 30;

/**
 * Preparar, convocar y seguir una convocatoria (S24). Sin `id` es nueva y queda como borrador. Una vez
 * convocada solo cambian fecha, horas, lugar y observaciones; el orden del día y los destinatarios
 * quedan fijos. Convocar, reenviar, avisar de un cambio, cancelar y borrar piden confirmación.
 */
@Component({
  selector: 'mn-convocatoria',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    MatSelectModule,
    NgTemplateOutlet,
    ReactiveFormsModule,
    RouterLink,
    TerminoPipe,
    TranslatePipe,
  ],
  templateUrl: './convocatoria.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConvocatoriaPagina implements OnInit {
  private readonly servicio = inject(ConvocatoriasService);
  private readonly actas = inject(ActasService);
  private readonly sesion = inject(SesionService);
  private readonly terminologia = inject(TerminologiaService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Parámetro de la ruta; sin él, convocatoria nueva. */
  readonly id = input<string>();

  protected readonly fechaHora = fechaHora;
  protected readonly fechaLarga = fechaLarga;
  protected readonly hora = hora;
  protected readonly nombreHermano = nombreHermano;
  protected readonly maxPuntos = MAX_PUNTOS;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly convocatoria = signal<ConvocatoriaDetalle | null>(null);
  protected readonly tipos = signal<TipoActo[]>([]);
  protected readonly perfiles = signal<PerfilDestinatario[]>([]);
  protected readonly hermanos = signal<HermanoDestinatario[]>([]);
  protected readonly resultados = signal<HermanoDestinatario[] | null>(null);
  protected readonly buscando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<{ clave: string; n?: number } | null>(null);
  protected readonly confirmar = signal<Confirmacion>(null);
  protected readonly alcance = signal<AlcanceConvocatoria | null>(null);
  protected readonly avisarCancelacion = signal(true);
  /** El orden del día está vacío al guardar. */
  protected readonly sinPuntos = signal(false);
  /** Hermanos que se añaden a una convocatoria ya enviada. */
  protected readonly nuevos = signal<HermanoDestinatario[]>([]);

  protected readonly esNuevo = computed(() => !this.id());
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('SECRETARIA:EDITAR');
  });
  /** Atajo a Tesorería para cobrar la asistencia de una convocatoria celebrada (S49). */
  protected readonly puedeCobrar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  /** En borrador (o nueva) se cambia todo. */

  protected readonly editableCompleta = computed(() => {
    const c = this.convocatoria();
    return this.puedeEditar() && (!c || c.estado === 'BORRADOR');
  });
  /** Convocada: solo la cita (fecha, horas, lugar y observaciones). */
  protected readonly soloCita = computed(
    () => this.puedeEditar() && this.convocatoria()?.estado === 'CONVOCADA',
  );

  protected readonly formulario = this.fb.group({
    tipoActoId: ['', [Validators.required]],
    titulo: ['', [Validators.maxLength(150)]],
    fecha: ['', [Validators.required]],
    horaPrimera: ['20:00', [Validators.required]],
    horaSegunda: [''],
    lugar: ['', [Validators.maxLength(200)]],
    observaciones: ['', [Validators.maxLength(2000)]],
    puntos: this.fb.array([this.fb.control('', [Validators.maxLength(500)])]),
    destino: ['TODOS' as DestinoConvocatoria],
    perfiles: [[] as string[]],
  });
  protected readonly buscar = this.fb.control('');

  async ngOnInit(): Promise<void> {
    await this.cargar();
    // Al pasar de «nueva» a su dirección propia el componente es otro: el aviso llega en el estado.
    const previo: unknown = history.state?.aviso;
    if (typeof previo === 'string') this.aviso.set({ clave: previo });
  }

  protected get puntos() {
    return this.formulario.controls.puntos;
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const id = this.id();
      const [convocatoria, tipos, perfiles] = await Promise.all([
        id ? this.servicio.detalle(id) : Promise.resolve(null),
        this.servicio.tiposActo(),
        this.puedeEditar() ? this.servicio.perfiles() : Promise.resolve([]),
      ]);
      this.tipos.set(tipos);
      this.perfiles.set(perfiles);
      if (convocatoria) {
        this.rellenar(convocatoria);
        if (convocatoria.estado !== 'BORRADOR') {
          this.alcance.set(await this.servicio.alcance(convocatoria.id));
        }
      } else {
        this.ajustarEdicion();
      }
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected errorServidor(campo: string): string | null {
    return this.erroresCampos().find((c) => c.campo === campo)?.mensaje ?? null;
  }

  protected enLaSede(): void {
    this.formulario.controls.lugar.setValue(this.terminologia.texto('sede', { mayuscula: true }));
    this.formulario.markAsDirty();
  }

  // --- Orden del día -------------------------------------------------------------------------------

  protected anadirPunto(): void {
    if (this.puntos.length >= MAX_PUNTOS) return;
    this.puntos.push(this.fb.control('', [Validators.maxLength(500)]));
    this.formulario.markAsDirty();
  }

  protected quitarPunto(i: number): void {
    if (this.puntos.length <= 1) return;
    this.puntos.removeAt(i);
    this.formulario.markAsDirty();
  }

  protected moverPunto(i: number, delta: -1 | 1): void {
    const destino = i + delta;
    if (destino < 0 || destino >= this.puntos.length) return;
    const control = this.puntos.at(i);
    this.puntos.removeAt(i);
    this.puntos.insert(destino, control);
    this.formulario.markAsDirty();
    this.aviso.set({ clave: 'secretaria.convocatoria.punto_movido', n: destino + 1 });
  }

  // --- Destinatarios ------------------------------------------------------------------------------

  protected perfilElegido(id: string): boolean {
    return this.formulario.controls.perfiles.value.includes(id);
  }

  protected cambiarPerfil(id: string, elegido: boolean): void {
    const actuales = this.formulario.controls.perfiles.value.filter((p) => p !== id);
    this.formulario.controls.perfiles.setValue(elegido ? [...actuales, id] : actuales);
    this.formulario.markAsDirty();
  }

  protected async buscarHermanos(): Promise<void> {
    const texto = this.buscar.value.trim();
    if (!texto) {
      this.resultados.set(null);
      return;
    }
    this.buscando.set(true);
    try {
      const elegidos = new Set([...this.hermanos(), ...this.nuevos()].map((h) => h.id));
      const encontrados = await this.servicio.buscarHermanos(texto);
      this.resultados.set(encontrados.filter((h) => !elegidos.has(h.id)));
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.buscando.set(false);
    }
  }

  /** En borrador se añade a la selección; convocada, a la lista de nuevos convocados. */
  protected anadirHermano(hermano: HermanoDestinatario): void {
    if (this.soloCita()) {
      this.nuevos.update((lista) => [...lista, hermano]);
    } else {
      this.hermanos.update((lista) => [...lista, hermano]);
      this.formulario.markAsDirty();
    }
    this.resultados.update((lista) => (lista ?? []).filter((h) => h.id !== hermano.id));
  }

  protected quitarHermano(hermano: HermanoDestinatario): void {
    this.hermanos.update((lista) => lista.filter((h) => h.id !== hermano.id));
    this.formulario.markAsDirty();
  }

  protected quitarNuevo(hermano: HermanoDestinatario): void {
    this.nuevos.update((lista) => lista.filter((h) => h.id !== hermano.id));
  }

  protected async anadirConvocados(): Promise<void> {
    const id = this.id();
    if (!id || !this.nuevos().length || this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      const n = this.nuevos().length;
      this.rellenar(
        await this.servicio.anadirConvocados(
          id,
          this.nuevos().map((h) => h.id),
        ),
      );
      this.nuevos.set([]);
      this.resultados.set(null);
      this.buscar.setValue('');
      this.alcance.set(await this.servicio.alcance(id));
      this.aviso.set({ clave: 'secretaria.convocatoria.anadidos', n });
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  // --- Guardar y acciones ---------------------------------------------------------------------------

  protected async guardar(): Promise<boolean> {
    if (this.ocupado()) return false;
    this.limpiarMensajes();
    if (this.formulario.invalid || !this.hayPuntos()) {
      this.formulario.markAllAsTouched();
      this.sinPuntos.set(!this.hayPuntos());
      return false;
    }
    this.ocupado.set(true);
    try {
      const datos = this.datos();
      const id = this.id();
      const guardada = id
        ? await this.servicio.guardar(id, datos)
        : await this.servicio.crear(datos);
      this.rellenar(guardada);
      this.aviso.set({
        clave:
          guardada.estado === 'CONVOCADA'
            ? 'secretaria.convocatoria.guardada_convocada'
            : 'secretaria.convocatoria.guardada',
      });
      if (!id) {
        await this.router.navigate(['/gestion/secretaria/convocatorias', guardada.id], {
          replaceUrl: true,
          state: { aviso: 'secretaria.convocatoria.guardada' },
        });
      }
      return true;
    } catch (e) {
      this.mostrarError(e);
      return false;
    } finally {
      this.ocupado.set(false);
    }
  }

  /** Abre una confirmación de envío con el alcance actualizado (guardando antes lo pendiente). */
  protected async pedir(accion: 'convocar' | 'reenviar' | 'cambio' | 'cancelar'): Promise<void> {
    if (this.formulario.dirty && !(await this.guardar())) return;
    const id = this.id();
    if (!id) return;
    this.limpiarMensajes();
    try {
      this.alcance.set(await this.servicio.alcance(id));
      this.avisarCancelacion.set(this.convocatoria()?.estado === 'CONVOCADA');
      this.confirmar.set(accion);
    } catch (e) {
      this.mostrarError(e);
    }
  }

  protected async convocar(): Promise<void> {
    await this.enviar((id) => this.servicio.convocar(id), 'secretaria.convocatoria.convocada');
  }

  protected async reenviar(): Promise<void> {
    await this.enviar((id) => this.servicio.reenviar(id), 'secretaria.convocatoria.reenviada');
  }

  protected async avisarCambio(): Promise<void> {
    await this.enviar(
      (id) => this.servicio.avisarCambio(id),
      'secretaria.convocatoria.cambio_avisado',
    );
  }

  protected async cancelar(): Promise<void> {
    await this.enviar(
      (id) => this.servicio.cancelar(id, this.avisarCancelacion()),
      'secretaria.convocatoria.cancelada',
    );
  }

  /** Crea el acta de la convocatoria celebrada y abre su editor (S25). */
  protected async redactarActa(): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      const acta = await this.actas.crear(id);
      await this.router.navigate(['/gestion/secretaria/actas', acta.id]);
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async borrar(): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      await this.servicio.borrar(id);
      await this.router.navigate(['/gestion/secretaria/convocatorias']);
    } catch (e) {
      this.confirmar.set(null);
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  private async enviar(
    llamada: (id: string) => Promise<ResultadoEnvio>,
    mensaje: string,
  ): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      const resultado = await llamada(id);
      this.rellenar(await this.servicio.detalle(id));
      this.alcance.set(await this.servicio.alcance(id));
      this.aviso.set({ clave: mensaje, n: resultado.correos });
    } catch (e) {
      this.mostrarError(e);
      if (esErrorApi(e) && e.codigo === 'estado_no_valido') await this.cargar();
    } finally {
      this.confirmar.set(null);
      this.ocupado.set(false);
    }
  }

  private hayPuntos(): boolean {
    return this.puntos.getRawValue().some((p) => p.trim().length > 0);
  }

  private datos(): DatosConvocatoria {
    const v = this.formulario.getRawValue();
    const seleccion = v.destino === 'SELECCION';
    return {
      tipoActoId: v.tipoActoId,
      titulo: v.titulo.trim() || null,
      fecha: v.fecha,
      horaPrimera: v.horaPrimera,
      horaSegunda: v.horaSegunda || null,
      lugar: v.lugar.trim() || null,
      observaciones: v.observaciones.trim() || null,
      puntos: v.puntos.map((p) => p.trim()).filter((p) => p.length > 0),
      destino: v.destino,
      perfiles: seleccion ? v.perfiles : [],
      hermanos: seleccion ? this.hermanos().map((h) => h.id) : [],
    };
  }

  private rellenar(c: ConvocatoriaDetalle): void {
    this.convocatoria.set(c);
    this.hermanos.set(c.hermanos);
    this.puntos.clear();
    for (const p of c.puntos.length ? c.puntos : ['']) {
      this.puntos.push(this.fb.control(p, [Validators.maxLength(500)]));
    }
    this.formulario.reset({
      tipoActoId: c.tipoActo?.id ?? '',
      titulo: c.titulo,
      fecha: c.fecha,
      horaPrimera: hora(c.horaPrimera),
      horaSegunda: hora(c.horaSegunda),
      lugar: c.lugar ?? '',
      observaciones: c.observaciones ?? '',
      destino: c.destino,
      perfiles: c.perfiles.map((p) => p.id),
    });
    this.ajustarEdicion();
  }

  /** Activa solo los campos que se pueden cambiar en el estado actual. */
  private ajustarEdicion(): void {
    if (this.editableCompleta()) {
      this.formulario.enable({ emitEvent: false });
      return;
    }
    this.formulario.disable({ emitEvent: false });
    if (this.soloCita()) {
      for (const campo of [
        'fecha',
        'horaPrimera',
        'horaSegunda',
        'lugar',
        'observaciones',
      ] as const) {
        this.formulario.controls[campo].enable({ emitEvent: false });
      }
    }
  }

  private limpiarMensajes(): void {
    this.sinPuntos.set(false);
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
  }

  private mostrarError(e: unknown): void {
    this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    this.erroresCampos.set(esErrorApi(e) ? e.campos : []);
  }
}
