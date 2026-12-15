import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CensoService, Renumeracion, nombreCompleto } from './censo.service';

/**
 * Renumeración del censo por antigüedad (S16): vista previa de los números que cambian y confirmación
 * explícita. Si el censo cambia entre medias, el servidor rechaza la confirmación y se muestra la
 * propuesta nueva.
 */
@Component({
  selector: 'mn-renumerar',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './renumerar.html',
  styleUrl: './renumerar.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RenumerarPagina implements OnInit {
  private readonly servicio = inject(CensoService);

  protected readonly nombreCompleto = nombreCompleto;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly propuesta = signal<Renumeracion | null>(null);
  protected readonly confirmando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly hecho = signal<number | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.propuesta.set(await this.servicio.propuestaRenumeracion());
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected pedirConfirmacion(): void {
    this.error.set(null);
    this.hecho.set(null);
    this.confirmando.set(true);
  }

  protected cancelar(): void {
    this.confirmando.set(false);
  }

  protected async renumerar(): Promise<void> {
    const propuesta = this.propuesta();
    if (!propuesta || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.propuesta.set(await this.servicio.renumerar(propuesta.huella));
      this.hecho.set(propuesta.cambios.length);
      this.confirmando.set(false);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      this.confirmando.set(false);
      if (esErrorApi(e) && e.codigo === 'renumeracion_desactualizada') {
        this.propuesta.set(await this.servicio.propuestaRenumeracion());
      }
    } finally {
      this.ocupado.set(false);
    }
  }
}
