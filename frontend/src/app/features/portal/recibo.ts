import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { euros, fechaCorta } from '../gestion/tesoreria/tesoreria.service';
import {
  DetalleReciboPortal,
  RecibosPortalService,
  claveEstadoPortal,
} from './recibos-portal.service';

/** Uno de mis recibos (S32): datos, estado, pagos registrados y descarga en PDF. */
@Component({
  selector: 'mn-recibo-portal',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './recibo.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReciboPortalPagina implements OnInit {
  private readonly servicio = inject(RecibosPortalService);

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly claveEstado = claveEstadoPortal;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly detalle = signal<DetalleReciboPortal | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly descargando = signal(false);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      this.detalle.set(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && (e.codigo === 'no_encontrado' || e.codigo === 'sin_ficha')) {
        this.mensaje.set(
          e.codigo === 'sin_ficha' ? 'portal.sin_ficha' : 'portal.recibos.no_encontrado',
        );
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected async descargar(): Promise<void> {
    this.error.set(null);
    this.descargando.set(true);
    try {
      await this.servicio.pdf(this.id());
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(false);
    }
  }
}
