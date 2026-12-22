import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { IngresoHermanoSeccion } from './ingreso-hermano';
import {
  CuotaHermano,
  FRACCIONAMIENTOS,
  Fraccionamiento,
  TesoreriaService,
  euros,
} from './tesoreria.service';

/**
 * Sección «Cuota y recibos» de la ficha del hermano (S27): categoría, cuota anual, fraccionamiento
 * propio (con `TESORERIA:EDITAR`) y sus recibos. Solo se muestra con `TESORERIA:VER`.
 */
@Component({
  selector: 'mn-cuota-hermano',
  imports: [IngresoHermanoSeccion, MatButtonModule, TranslatePipe],
  templateUrl: './cuota-hermano.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CuotaHermanoSeccion {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);

  readonly hermanoId = input.required<string>();

  protected readonly euros = euros;
  protected readonly opciones = FRACCIONAMIENTOS;
  protected readonly cuota = signal<CuotaHermano | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeVer = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:VER');
  });
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });

  constructor() {
    effect(() => {
      const id = this.hermanoId();
      if (!this.puedeVer()) return;
      untracked(() => void this.cargar(id));
    });
  }

  protected readonly pendientes = computed(() => {
    const recibos = this.cuota()?.recibos ?? [];
    const sin = recibos.filter((r) => r.estado === 'PENDIENTE');
    return { n: sin.length, importe: sin.reduce((suma, r) => suma + r.importe, 0) };
  });
  protected readonly anulando = signal(false);
  private readonly traductor = inject(TranslateService);
  protected readonly motivo = signal(
    this.traductor.instant('tesoreria.hermano.motivo_baja') as string,
  );

  protected async anularPendientes(): Promise<void> {
    const motivo = this.motivo().trim();
    if (this.ocupado() || !motivo) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await this.servicio.anularPendientesDeBaja(this.hermanoId(), motivo);
      this.anulando.set(false);
      this.aviso.set('tesoreria.hermano.anulados');
      await this.cargar(this.hermanoId());
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async cambiar(valor: string): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      const nuevo = valor === '' ? null : (valor as Fraccionamiento);
      const cuota = await this.servicio.cambiarFraccionamiento(this.hermanoId(), nuevo);
      this.cuota.set(cuota);
      this.aviso.set(
        cuota.bloqueado ? 'tesoreria.hermano.desde_siguiente' : 'tesoreria.hermano.guardado',
      );
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async cargar(id: string): Promise<void> {
    try {
      this.cuota.set(await this.servicio.deHermano(id));
    } catch {
      this.cuota.set(null);
    }
  }
}
