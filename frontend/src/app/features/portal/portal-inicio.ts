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
import { CalendarioPortalService } from './calendario-portal.service';
import { DocumentoPortal, DocumentosPortalService } from './documentos-portal.service';
import { Evento, fechas, horario } from '../../shared/calendario/calendario';

/** Anuncios que se muestran en el inicio. */
const ULTIMOS_ANUNCIOS = 3;

/**
 * Inicio del portal del hermano (S20): saludo, mis datos, mi familia y el estado de mi solicitud de
 * cambio, los últimos anuncios del tablón (S21), los próximos eventos del calendario (S22) y los
 * documentos recientes (S23). Los
 * recibos se añaden con su *slice* (S32).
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
  private readonly calendario = inject(CalendarioPortalService);
  private readonly biblioteca = inject(DocumentosPortalService);

  protected readonly nombrePersona = nombrePersona;
  protected readonly claveCampo = claveCampo;
  protected readonly fechaHora = fechaHora;
  protected readonly fechas = fechas;
  protected readonly horario = horario;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly inicio = signal<InicioPortal | null>(null);
  /** Últimos anuncios; null si no se han podido cargar (no impide ver el resto del inicio). */
  protected readonly anuncios = signal<AnuncioPortalResumen[] | null>(null);
  /** Próximos eventos; null si no se han podido cargar. */
  protected readonly eventos = signal<Evento[] | null>(null);
  /** Documentos recientes; null si no se han podido cargar. */
  protected readonly documentos = signal<DocumentoPortal[] | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [inicio, anuncios, eventos, documentos] = await Promise.all([
        this.servicio.inicio(),
        this.tablon.listar(0).catch(() => null),
        this.calendario.proximos().catch(() => null),
        this.biblioteca.recientes().catch(() => null),
      ]);
      this.inicio.set(inicio);
      this.anuncios.set(anuncios ? anuncios.elementos.slice(0, ULTIMOS_ANUNCIOS) : null);
      this.eventos.set(eventos);
      this.documentos.set(documentos);
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }
}
