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
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora } from '../../portal/portal.service';
import {
  ASISTENCIAS,
  Asistencia,
  ConvocatoriaDetalle,
  Convocado,
  ConvocatoriasService,
  fechaLarga,
  hora,
} from './convocatorias.service';

/** Quita tildes y pasa a minúsculas para buscar por nombre. */
function normalizar(texto: string): string {
  return texto.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

/**
 * Asistencia y quórum de una convocatoria (S24), pensada para usarla con el móvil en la puerta: buscar
 * por número o nombre, marcar presente / ausente / excusado y ver al momento si hay quórum. Se registra
 * desde el día de la reunión hasta que se cierra; cerrada, la convocatoria queda como celebrada.
 */
@Component({
  selector: 'mn-asistencia',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './asistencia.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AsistenciaPagina implements OnInit {
  private readonly servicio = inject(ConvocatoriasService);
  private readonly sesion = inject(SesionService);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly asistencias = ASISTENCIAS;
  protected readonly fechaLarga = fechaLarga;
  protected readonly fechaHora = fechaHora;
  protected readonly hora = hora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly convocatoria = signal<ConvocatoriaDetalle | null>(null);
  protected readonly convocados = signal<Convocado[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly confirmarCierre = signal(false);
  protected readonly texto = signal('');

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('SECRETARIA:EDITAR');
  });
  protected readonly puedeMarcar = computed(
    () => this.puedeEditar() && !!this.convocatoria()?.asistenciaAbierta,
  );
  protected readonly visibles = computed(() => {
    const buscado = normalizar(this.texto().trim());
    if (!buscado) return this.convocados();
    return this.convocados().filter(
      (c) => normalizar(c.nombre).includes(buscado) || String(c.numero ?? '') === buscado,
    );
  });
  protected readonly confirmados = computed(
    () => this.convocados().filter((c) => c.confirmacion === 'SI').length,
  );

  protected readonly buscar = this.fb.control('');
  protected readonly quorum = this.fb.group({
    mitadMasUno: [true],
    primera: [50, [Validators.min(0), Validators.max(100)]],
    segunda: [0, [Validators.required, Validators.min(0), Validators.max(100)]],
  });

  ngOnInit(): void {
    this.buscar.valueChanges.subscribe((v) => this.texto.set(v));
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [convocatoria, convocados] = await Promise.all([
        this.servicio.detalle(this.id()),
        this.servicio.convocados(this.id()),
      ]);
      this.rellenar(convocatoria);
      this.convocados.set(convocados);
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async marcar(convocado: Convocado, asistencia: Asistencia): Promise<void> {
    await this.cambiar([{ convocadoId: convocado.id, asistencia }]);
  }

  protected async todosPresentes(): Promise<void> {
    await this.cambiar(
      this.visibles().map((c) => ({ convocadoId: c.id, asistencia: 'PRESENTE' as Asistencia })),
      'secretaria.asistencia.todos_marcados',
    );
  }

  protected async guardarQuorum(): Promise<void> {
    if (this.quorum.invalid || this.ocupado()) {
      this.quorum.markAllAsTouched();
      return;
    }
    const v = this.quorum.getRawValue();
    await this.accion(
      () => this.servicio.cambiarQuorum(this.id(), v.mitadMasUno ? null : v.primera, v.segunda),
      'secretaria.asistencia.quorum_guardado',
    );
  }

  protected async cerrar(): Promise<void> {
    await this.accion(
      () => this.servicio.cerrarAsistencia(this.id()),
      'secretaria.asistencia.cerrada',
    );
    this.confirmarCierre.set(false);
  }

  protected async reabrir(): Promise<void> {
    await this.accion(
      () => this.servicio.reabrirAsistencia(this.id()),
      'secretaria.asistencia.reabierta',
    );
  }

  private async cambiar(
    cambios: { convocadoId: string; asistencia: Asistencia }[],
    mensaje: string | null = null,
  ): Promise<void> {
    if (!cambios.length) return;
    const ok = await this.accion(() => this.servicio.marcar(this.id(), cambios), mensaje);
    if (ok) {
      const nuevos = new Map(cambios.map((c) => [c.convocadoId, c.asistencia]));
      this.convocados.update((lista) =>
        lista.map((c) => (nuevos.has(c.id) ? { ...c, asistencia: nuevos.get(c.id)! } : c)),
      );
    }
  }

  private async accion(
    llamada: () => Promise<ConvocatoriaDetalle>,
    mensaje: string | null,
  ): Promise<boolean> {
    if (this.ocupado()) return false;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.rellenar(await llamada());
      if (mensaje) this.aviso.set(mensaje);
      return true;
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      if (esErrorApi(e) && e.codigo === 'estado_no_valido') await this.cargar();
      return false;
    } finally {
      this.ocupado.set(false);
    }
  }

  private rellenar(c: ConvocatoriaDetalle): void {
    this.convocatoria.set(c);
    this.quorum.reset({
      mitadMasUno: c.quorum.quorumPrimera === null,
      primera: c.quorum.quorumPrimera ?? 50,
      segunda: c.quorum.quorumSegunda,
    });
    if (!this.puedeEditar() || c.estado === 'CELEBRADA' || c.estado === 'CANCELADA') {
      this.quorum.disable({ emitEvent: false });
    } else {
      this.quorum.enable({ emitEvent: false });
    }
  }
}
