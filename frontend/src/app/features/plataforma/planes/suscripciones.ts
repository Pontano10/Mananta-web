import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { NavegacionPlataforma } from '../navegacion-plataforma';
import { PlanesService, ResumenSuscripciones, euros } from './planes.service';

/** Resumen de la suscripción de todas las entidades: plan, hermanos activos, cuota y total (S38). */
@Component({
  selector: 'mn-suscripciones',
  imports: [EstadoContenido, NavegacionPlataforma, RouterLink, TranslatePipe],
  templateUrl: './suscripciones.html',
  styleUrls: ['../entidades/entidades.scss', './planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SuscripcionesPagina implements OnInit {
  private readonly servicio = inject(PlanesService);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly resumen = signal<ResumenSuscripciones | null>(null);
  protected readonly euros = euros;

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const resumen = await this.servicio.resumen();
      this.resumen.set(resumen);
      this.estado.set(resumen.entidades.length === 0 ? 'vacio' : 'listo');
    } catch {
      this.estado.set('error');
    }
  }
}
