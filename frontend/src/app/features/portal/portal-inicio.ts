import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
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
import { AnuncioPortalResumen, TablonPortalService } from './tablon-portal.service';

/** Anuncios que se muestran en el inicio. */
const ULTIMOS_ANUNCIOS = 3;

/**
 * Inicio del portal del hermano (S20): saludo, mis datos, mi familia y el estado de mi solicitud de
 * cambio, y los últimos anuncios del tablón (S21). Eventos y recibos se añaden con sus *slices* (S22,
 * S32).
 */
@Component({
  selector: 'mn-portal-inicio',
  imports: [EstadoContenido, NgTemplateOutlet, RouterLink, TranslatePipe],
  templateUrl: './portal-inicio.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PortalInicioPagina implements OnInit {
  private readonly servicio = inject(PortalService);
  private readonly tablon = inject(TablonPortalService);

  protected readonly nombrePersona = nombrePersona;
  protected readonly claveCampo = claveCampo;
  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly inicio = signal<InicioPortal | null>(null);
  /** Últimos anuncios; null si no se han podido cargar (no impide ver el resto del inicio). */
  protected readonly anuncios = signal<AnuncioPortalResumen[] | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [inicio, anuncios] = await Promise.all([
        this.servicio.inicio(),
        this.tablon.listar(0).catch(() => null),
      ]);
      this.inicio.set(inicio);
      this.anuncios.set(anuncios ? anuncios.elementos.slice(0, ULTIMOS_ANUNCIOS) : null);
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }
}
