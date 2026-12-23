import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { IngresoHermanoSeccion } from './ingreso-hermano';
import {
  AltaSinIngreso,
  PaginaCuotasExtra,
  TesoreriaService,
  euros,
  fechaCorta,
} from './tesoreria.service';

/**
 * Lista de cuotas extraordinarias de la entidad (S28). Con `?ingreso=1`, las cuotas de ingreso y las altas recientes
 * a las que aún no se les ha cobrado (S50).
 */
@Component({
  selector: 'mn-extraordinarias',
  imports: [EstadoContenido, IngresoHermanoSeccion, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './extraordinarias.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExtraordinariasPagina {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaCuotasExtra | null>(null);
  protected readonly numeroPagina = signal(0);
  protected readonly ingreso = signal(false);
  protected readonly altas = signal<AltaSinIngreso[]>([]);
  /** Alta cuyo cobro está abierto. */
  protected readonly cobrando = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  constructor() {
    inject(ActivatedRoute)
      .queryParamMap.pipe(takeUntilDestroyed())
      .subscribe((p) => {
        this.ingreso.set(p.get('ingreso') === '1');
        this.numeroPagina.set(0);
        this.cobrando.set(null);
        this.altas.set([]);
        void this.cargar();
      });
  }

  /** Tras cobrarla, el alta sale de la lista de pendientes y la cuota entra en la de abajo. */
  protected alCobrar(): void {
    this.cobrando.set(null);
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    const ingreso = this.ingreso();
    this.estado.set('cargando');
    if (ingreso) void this.cargarAltas();
    try {
      const pagina = await this.servicio.extraordinarias(this.numeroPagina(), ingreso);
      if (ingreso !== this.ingreso()) return;
      this.pagina.set(pagina);
      this.estado.set(pagina.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  private async cargarAltas(): Promise<void> {
    try {
      this.altas.set(await this.servicio.altasSinIngreso());
    } catch {
      this.altas.set([]);
    }
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }
}
