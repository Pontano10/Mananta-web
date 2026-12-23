import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { MisDatos, PortalService, fechaCorta, nombrePersona } from './portal.service';

/**
 * Mi ficha en modo consulta (S20). Para corregir algo, se pide a Secretaría. Desde aquí descargo todos mis datos y
 * leo la información de protección de datos (S44).
 */
@Component({
  selector: 'mn-mis-datos',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './mis-datos.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MisDatosPagina implements OnInit {
  private readonly servicio = inject(PortalService);

  protected readonly nombrePersona = nombrePersona;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly datos = signal<MisDatos | null>(null);
  protected readonly descargando = signal(false);
  protected readonly errorDescarga = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      this.datos.set(await this.servicio.misDatos());
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'sin_ficha') {
        this.mensaje.set('portal.sin_ficha');
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  /** Descarga todos mis datos (RGPD arts. 15 y 20, S44). */
  protected async descargar(): Promise<void> {
    if (this.descargando()) return;
    this.errorDescarga.set(null);
    this.descargando.set(true);
    try {
      await this.servicio.descargarMisDatos();
    } catch (e) {
      this.errorDescarga.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(false);
    }
  }

  protected direccion(d: MisDatos): string {
    const lugar = [d.codigoPostal, d.localidad].filter((x) => !!x).join(' ');
    return [d.direccion, lugar, d.provincia].filter((x) => !!x).join(', ');
  }
}
