import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CobroForm, hoyMadrid } from './cobro-form';
import { InformesService } from './informes.service';
import {
  FilaMorosidad,
  PaginaMorosidad,
  Recibo,
  TesoreriaService,
  euros,
  fechaCorta,
} from './tesoreria.service';

/**
 * Pendientes y morosidad por pagador, con cobro conjunto y exportación a Excel (S29); deuda por antigüedad y PDF
 * (S35). Se usa como pestaña de los informes de tesorería ({@link incrustada}).
 */
@Component({
  selector: 'mn-morosidad',
  imports: [CobroForm, EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './morosidad.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MorosidadPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly informes = inject(InformesService);
  private readonly traductor = inject(TranslateService);

  /** Dentro de la página de informes: sin título propio. */
  readonly incrustada = input(false);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaMorosidad | null>(null);
  protected readonly hasta = signal(hoyMadrid());
  protected readonly numeroPagina = signal(0);
  protected readonly elegido = signal<FilaMorosidad | null>(null);
  protected readonly recibos = signal<Recibo[]>([]);
  protected readonly cobrando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  /** Tramos de antigüedad con deuda de un pagador, en una línea. */
  protected tramos(f: FilaMorosidad): string {
    const partes: [string, number][] = [
      ['tesoreria.moroso.tramo.30', f.hasta30],
      ['tesoreria.moroso.tramo.90', f.hasta90],
      ['tesoreria.moroso.tramo.365', f.hasta365],
      ['tesoreria.moroso.tramo.mas', f.masDeUnAnio],
    ];
    return partes
      .filter(([, importe]) => importe > 0)
      .map(([clave, importe]) => `${this.traductor.instant(clave)}: ${euros(importe)}`)
      .join(' · ');
  }

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.elegido.set(null);
    try {
      const p = await this.servicio.morosidad(undefined, this.hasta(), this.numeroPagina());
      this.pagina.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected cambiarFecha(valor: string): void {
    if (!valor) return;
    this.hasta.set(valor);
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async ver(fila: FilaMorosidad): Promise<void> {
    this.error.set(null);
    this.cobrando.set(false);
    try {
      this.recibos.set(
        await this.servicio.morosidadDePagador(fila.pagadorId, undefined, this.hasta()),
      );
      this.elegido.set(fila);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected async cobrado(): Promise<void> {
    this.cobrando.set(false);
    await this.cargar();
  }

  protected async exportar(formato: 'excel' | 'pdf' = 'excel'): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (formato === 'pdf') {
        await this.informes.morosidadPdf(this.hasta());
      } else {
        await this.servicio.excelMorosidad(undefined, this.hasta());
      }
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
