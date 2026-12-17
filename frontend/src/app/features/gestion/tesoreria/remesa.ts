import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  AdeudoRemesa,
  DetalleRemesa,
  MOTIVOS_CUENTA_INVALIDA,
  MOTIVOS_DEVOLUCION,
  TesoreriaService,
  euros,
  fechaCorta,
  importeEditable,
  leerImporte,
} from './tesoreria.service';

/**
 * Detalle de una remesa: cargos, descargas, marcar como cargada y anular (S30); marcar un cargo como devuelto y
 * volver a remesar sus recibos (S31).
 */
@Component({
  selector: 'mn-remesa',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './remesa.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RemesaPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly traductor = inject(TranslateService);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly remesa = signal<DetalleRemesa | null>(null);
  protected readonly anulando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly formulario = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });

  protected readonly motivos = MOTIVOS_DEVOLUCION;
  /** Cargo que se está marcando como devuelto. */
  protected readonly devolviendo = signal<string | null>(null);
  protected readonly rechazando = signal(false);
  /** Cargos cuyos recibos ya se han vuelto a remesar en esta visita (el botón desaparece). */
  protected readonly vueltos = signal<Set<string>>(new Set());
  /** Gastos por defecto de la configuración; se piden al abrir la primera devolución. */
  protected readonly gastosDefecto = signal<number | null>(null);
  protected readonly devolucion = new FormGroup({
    motivo: new FormControl('MS02', { nonNullable: true, validators: [Validators.required] }),
    fecha: new FormControl('', { nonNullable: true }),
    gastos: new FormControl('', { nonNullable: true }),
  });

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    const id = this.ruta.snapshot.paramMap.get('id');
    if (!id) {
      this.estado.set('error');
      return;
    }
    this.estado.set('cargando');
    try {
      this.remesa.set(await this.servicio.remesa(id));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected fechaHora(instante: string | null): string {
    return instante
      ? new Intl.DateTimeFormat('es-ES', {
          dateStyle: 'short',
          timeStyle: 'short',
          timeZone: 'Europe/Madrid',
        }).format(new Date(instante))
      : '';
  }

  protected async descargar(tipo: 'XML' | 'XLSX' | 'PDF'): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    await this.hacer(async () => {
      if (tipo === 'XML') await this.servicio.ficheroRemesa(r.id);
      else await this.servicio.relacionRemesa(r.id, tipo);
    });
  }

  protected async cargarEnBanco(): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    if (!window.confirm(this.traductor.instant('tesoreria.remesas.confirmar_cargar'))) return;
    await this.hacer(async () => {
      this.remesa.set(await this.servicio.cargarRemesa(r.id));
      this.aviso.set('tesoreria.remesas.cargada_ok');
    });
  }

  protected abrirAnulacion(): void {
    this.formulario.reset();
    this.error.set(null);
    this.anulando.set(true);
  }

  protected async anular(): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return;
    }
    const motivo = this.formulario.getRawValue().motivo;
    await this.hacer(async () => {
      try {
        this.remesa.set(await this.servicio.anularRemesa(r.id, motivo));
      } catch (e) {
        // Ya descargada o con la fecha de cobro alcanzada: si el banco la cobró, anularla haría cobrar dos veces.
        if (!esErrorApi(e) || e.codigo !== 'remesa_descargada') throw e;
        if (
          !window.confirm(this.traductor.instant('tesoreria.remesas.confirmar_anular_descargada'))
        )
          return;
        this.remesa.set(await this.servicio.anularRemesa(r.id, motivo, true));
      }
      this.anulando.set(false);
      this.aviso.set('tesoreria.remesas.anulada_ok');
    });
  }

  protected abrirRechazo(): void {
    this.devolucion.reset({ motivo: 'MS03', fecha: '', gastos: '' });
    this.error.set(null);
    this.devolviendo.set(null);
    this.rechazando.set(true);
  }

  /** El banco rechazó toda la remesa ya cargada. */
  protected async rechazar(): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    const v = this.devolucion.getRawValue();
    const gastos = v.gastos.trim() ? leerImporte(v.gastos) : 0;
    if (gastos === null || gastos > 100) {
      this.error.set('tesoreria.devoluciones.gastos_error');
      return;
    }
    const pendientes = r.lista.filter((a) => !a.devolucion).length;
    if (
      !window.confirm(
        this.traductor.instant('tesoreria.devoluciones.confirmar_rechazo', { n: pendientes }),
      )
    ) {
      return;
    }
    await this.hacer(async () => {
      this.remesa.set(
        await this.servicio.rechazarRemesa(r.id, {
          motivo: v.motivo,
          fecha: v.fecha || null,
          gastos,
        }),
      );
      this.rechazando.set(false);
      this.aviso.set('tesoreria.devoluciones.rechazo_ok');
    });
  }

  protected async abrirDevolucion(a: AdeudoRemesa): Promise<void> {
    if (!a.id) return;
    if (this.gastosDefecto() === null) {
      try {
        this.gastosDefecto.set((await this.servicio.configuracionRemesas()).gastosDevolucion);
      } catch {
        this.gastosDefecto.set(0);
      }
    }
    const g = this.gastosDefecto() ?? 0;
    this.devolucion.reset({ motivo: 'MS02', fecha: '', gastos: g > 0 ? importeEditable(g) : '' });
    this.error.set(null);
    this.devolviendo.set(a.id);
  }

  protected async marcarDevuelto(): Promise<void> {
    const r = this.remesa();
    const adeudo = this.devolviendo();
    if (!r || !adeudo || this.ocupado()) return;
    const v = this.devolucion.getRawValue();
    const gastos = v.gastos.trim() ? leerImporte(v.gastos) : 0;
    if (gastos === null || gastos > 100) {
      this.error.set('tesoreria.devoluciones.gastos_error');
      return;
    }
    await this.hacer(async () => {
      this.remesa.set(
        await this.servicio.marcarDevolucion(r.id, adeudo, {
          motivo: v.motivo,
          fecha: v.fecha || null,
          gastos,
        }),
      );
      this.devolviendo.set(null);
      this.aviso.set('tesoreria.devoluciones.marcado_ok');
    });
  }

  protected async volverARemesar(a: AdeudoRemesa): Promise<void> {
    if (this.ocupado() || !a.devolucion) return;
    const invalida = MOTIVOS_CUENTA_INVALIDA.includes(a.devolucion.motivo);
    const clave = invalida
      ? 'tesoreria.devoluciones.confirmar_volver_cuenta'
      : 'tesoreria.devoluciones.confirmar_volver';
    if (!window.confirm(this.traductor.instant(clave))) return;
    await this.hacer(async () => {
      await this.servicio.volverARemesar(
        a.recibos.map((rc) => rc.id),
        invalida,
      );
      this.vueltos.update((v) => new Set([...v, a.id ?? '']));
      this.aviso.set('tesoreria.devoluciones.vuelven_ok');
    });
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
