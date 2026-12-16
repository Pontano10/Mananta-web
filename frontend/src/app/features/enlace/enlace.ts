import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { fechaLarga } from '../gestion/secretaria/convocatorias.service';
import {
  EnlacesPublicosService,
  EnlaceVista,
  tokenDeFragmento,
} from '../gestion/secretaria/envios.service';

type Situacion = 'cargando' | 'listo' | 'no_disponible' | 'limite' | 'error';

/**
 * Página pública de un enlace de envío (S26), sin sesión. El token viene en el fragmento de la dirección
 * (`/enlace#token`): no viaja al servidor en la petición de la página ni en `Referer`. Un enlace que no se
 * puede usar, sea por lo que sea, se muestra igual: la persona no sabe si existió.
 */
@Component({
  selector: 'mn-enlace',
  imports: [MatButtonModule, TranslatePipe],
  templateUrl: './enlace.html',
  styleUrl: './enlace.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EnlacePagina implements OnInit {
  private readonly servicio = inject(EnlacesPublicosService);
  private readonly ruta = inject(ActivatedRoute);

  protected readonly fechaLarga = fechaLarga;
  protected readonly situacion = signal<Situacion>('cargando');
  protected readonly vista = signal<EnlaceVista | null>(null);
  protected readonly descargando = signal<number | null>(null);
  protected readonly errorDescarga = signal<string | null>(null);
  private token: string | null = null;

  ngOnInit(): void {
    this.token = tokenDeFragmento(this.ruta.snapshot.fragment);
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    if (!this.token) {
      this.situacion.set('no_disponible');
      return;
    }
    this.situacion.set('cargando');
    try {
      this.vista.set(await this.servicio.consultar(this.token));
      this.situacion.set('listo');
    } catch (e) {
      this.situacion.set(situacionDe(e));
    }
  }

  protected async descargar(orden: number): Promise<void> {
    if (!this.token || this.descargando() !== null) return;
    this.descargando.set(orden);
    this.errorDescarga.set(null);
    try {
      await this.servicio.descargar(this.token, orden);
    } catch (e) {
      this.errorDescarga.set(
        esErrorApi(e) && e.estado === 429
          ? 'enlace.demasiadas'
          : esErrorApi(e) && e.estado === 404
            ? 'enlace.elemento_no_disponible'
            : 'enlace.error_descarga',
      );
    } finally {
      this.descargando.set(null);
    }
  }
}

function situacionDe(e: unknown): Situacion {
  if (esErrorApi(e)) {
    if (e.estado === 404) return 'no_disponible';
    if (e.estado === 429) return 'limite';
  }
  return 'error';
}
