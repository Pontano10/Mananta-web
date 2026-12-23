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
  viewChild,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { CobroIngreso } from './cobro-ingreso';
import { IngresoHermano, TesoreriaService, euros, fechaCorta } from './tesoreria.service';

/**
 * Cuota de ingreso de un hermano (S50): lo ya cobrado y, con `TESORERIA:EDITAR`, el botón para cobrarla. Si ya tiene
 * una (por ejemplo, en un reingreso) hay que pedir a propósito cobrarla otra vez.
 */
@Component({
  selector: 'mn-ingreso-hermano',
  imports: [CobroIngreso, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './ingreso-hermano.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IngresoHermanoSeccion {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);

  readonly hermanoId = input.required<string>();
  /** Se ha cobrado: quien la contiene debe recargar los recibos. */
  readonly cobrada = output<void>();

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly datos = signal<IngresoHermano | null>(null);
  protected readonly abierto = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly recibos = signal<number | null>(null);
  private readonly campos = viewChild(CobroIngreso);

  protected readonly puedeCobrar = computed(() => {
    this.sesion.yo();
    const d = this.datos();
    return this.sesion.tienePermiso('TESORERIA:EDITAR') && !!d && !d.deBaja;
  });
  protected readonly visible = computed(() => {
    const d = this.datos();
    return !!d && (d.configuracion.activa || d.cobradas.length > 0);
  });

  constructor() {
    effect(() => {
      const id = this.hermanoId();
      untracked(() => {
        this.abierto.set(false);
        this.recibos.set(null);
        void this.cargar(id);
      });
    });
  }

  private async cargar(id: string): Promise<void> {
    try {
      this.datos.set(await this.servicio.ingresoDeHermano(id));
    } catch {
      this.datos.set(null);
    }
  }

  protected abrir(): void {
    this.error.set(null);
    this.recibos.set(null);
    this.abierto.set(true);
  }

  protected async cobrar(): Promise<void> {
    const d = this.datos();
    const leido = this.campos()?.leer();
    if (!d || !leido || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const r = await this.servicio.cobrarIngreso(this.hermanoId(), {
        ...leido,
        previas: d.cobradas.length,
      });
      this.abierto.set(false);
      this.recibos.set(r.recibos);
      await this.cargar(this.hermanoId());
      this.cobrada.emit();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      // Otra persona puede haberla cobrado: se enseña lo que hay ahora.
      if (esErrorApi(e) && e.codigo === 'ingreso_ya_cobrado') {
        this.abierto.set(false);
        await this.cargar(this.hermanoId());
      }
    } finally {
      this.ocupado.set(false);
    }
  }
}
