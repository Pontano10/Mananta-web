import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { TextoFormato } from '../../shared/texto-formato/texto-formato';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { Adjunto, tamanoLegible } from '../gestion/tablon/tablon.service';
import { fechaCorta, fechaHora } from './portal.service';
import { AnuncioPortal, TablonPortalService } from './tablon-portal.service';

/** Un anuncio de mi tablón (S21), con sus adjuntos. Si no me corresponde, «no encontrado». */
@Component({
  selector: 'mn-anuncio-portal',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TextoFormato, TranslatePipe],
  templateUrl: './anuncio.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AnuncioPortalPagina implements OnInit {
  private readonly servicio = inject(TablonPortalService);

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly fechaHora = fechaHora;
  protected readonly fechaCorta = fechaCorta;
  protected readonly tamanoLegible = tamanoLegible;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly anuncio = signal<AnuncioPortal | null>(null);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      this.anuncio.set(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && e.estado === 404) {
        this.mensaje.set('portal.tablon.no_encontrado');
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected async descargar(adjunto: Adjunto): Promise<void> {
    this.error.set(null);
    try {
      await this.servicio.descargar(this.id(), adjunto);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }
}
