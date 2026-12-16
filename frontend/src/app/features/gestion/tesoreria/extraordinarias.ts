import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { PaginaCuotasExtra, TesoreriaService, euros, fechaCorta } from './tesoreria.service';

/** Lista de cuotas extraordinarias de la entidad (S28). */
@Component({
  selector: 'mn-extraordinarias',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './extraordinarias.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExtraordinariasPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaCuotasExtra | null>(null);
  protected readonly numeroPagina = signal(0);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  ngOnInit(): Promise<void> {
    return this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const pagina = await this.servicio.extraordinarias(this.numeroPagina());
      this.pagina.set(pagina);
      this.estado.set(pagina.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }
}
