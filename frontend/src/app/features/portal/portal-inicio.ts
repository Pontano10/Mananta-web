import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import {
  InicioPortal,
  PortalService,
  claveCampo,
  fechaHora,
  nombrePersona,
} from './portal.service';

/**
 * Inicio del portal del hermano (S20): saludo, mis datos, mi familia y el estado de mi solicitud de
 * cambio. Anuncios, eventos y recibos se añaden con sus *slices* (S21, S22, S32).
 */
@Component({
  selector: 'mn-portal-inicio',
  imports: [EstadoContenido, RouterLink, TranslatePipe],
  templateUrl: './portal-inicio.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PortalInicioPagina implements OnInit {
  private readonly servicio = inject(PortalService);

  protected readonly nombrePersona = nombrePersona;
  protected readonly claveCampo = claveCampo;
  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly inicio = signal<InicioPortal | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.inicio.set(await this.servicio.inicio());
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }
}
