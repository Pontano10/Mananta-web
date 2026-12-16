import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  ConfiguracionRemesas,
  FORMAS_ENVIO,
  FormaEnvioRemesa,
  TesoreriaService,
  VistaPreviaRemesa,
  euros,
  fechaCorta,
} from './tesoreria.service';

/**
 * Nueva remesa en tres pasos (S30): fecha de cobro y forma de envío, revisión de los cargos (con lo que se queda
 * fuera y por qué) y generación, que descarga el fichero o la relación.
 */
@Component({
  selector: 'mn-remesa-nueva',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './remesa-nueva.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RemesaNuevaPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly router = inject(Router);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly formas = FORMAS_ENVIO;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly configuracion = signal<ConfiguracionRemesas | null>(null);
  protected readonly fechaCobro = signal('');
  protected readonly hasta = signal('');
  protected readonly forma = signal<FormaEnvioRemesa>('FICHERO_SEPA');
  protected readonly previa = signal<VistaPreviaRemesa | null>(null);
  protected readonly excluidos = signal<ReadonlySet<string>>(new Set());
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly seleccion = computed(() => {
    const p = this.previa();
    const fuera = this.excluidos();
    const adeudos = p ? p.adeudos.filter((a) => !fuera.has(a.pagadorId)) : [];
    const total = adeudos.reduce((s, a) => s + Math.round(a.importe * 100), 0) / 100;
    const recibos = adeudos.reduce((s, a) => s + a.recibos.length, 0);
    return { adeudos: adeudos.length, recibos, total };
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const c = await this.servicio.configuracionRemesas();
      this.configuracion.set(c);
      this.fechaCobro.set(c.fechaCobroSugerida);
      this.forma.set(c.formaEnvio);
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected cambiarFecha(valor: string): void {
    this.fechaCobro.set(valor);
    this.previa.set(null);
  }

  protected cambiarHasta(valor: string): void {
    this.hasta.set(valor);
    this.previa.set(null);
  }

  protected async verPrevia(): Promise<void> {
    if (this.ocupado() || !this.fechaCobro()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.previa.set(null);
    try {
      this.previa.set(
        await this.servicio.vistaPreviaRemesa(this.fechaCobro(), this.hasta() || null),
      );
      this.excluidos.set(new Set());
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected alternar(pagadorId: string, incluir: boolean): void {
    this.excluidos.update((actual) => {
      const nuevo = new Set(actual);
      if (incluir) nuevo.delete(pagadorId);
      else nuevo.add(pagadorId);
      return nuevo;
    });
  }

  protected async generar(): Promise<void> {
    const p = this.previa();
    if (this.ocupado() || !p || !this.seleccion().adeudos) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const remesa = await this.servicio.generarRemesa({
        fechaCobro: p.fechaCobro,
        hasta: p.hasta,
        formaEnvio: this.forma(),
        pagadoresExcluidos: [...this.excluidos()],
        totalEsperado: this.seleccion().total,
      });
      try {
        if (remesa.formaEnvio === 'FICHERO_SEPA') await this.servicio.ficheroRemesa(remesa.id);
        else await this.servicio.relacionRemesa(remesa.id, 'XLSX');
      } catch {
        // La remesa ya existe: se puede volver a descargar desde su detalle.
      }
      await this.router.navigate(['/gestion/tesoreria/remesas', remesa.id]);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      if (esErrorApi(e) && e.codigo === 'recibos_cambiados') this.previa.set(null);
    } finally {
      this.ocupado.set(false);
    }
  }
}
