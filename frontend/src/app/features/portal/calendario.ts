import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Rango } from '../../shared/calendario/calendario';
import { PaginaCalendario } from '../../shared/calendario/pagina-calendario';
import { VistaCalendario } from '../../shared/calendario/vista-calendario';
import { EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { CalendarioPortalService } from './calendario-portal.service';

/** Calendario de mi portal (S22): los eventos que me corresponden, en vista de mes, semana o lista. */
@Component({
  selector: 'mn-calendario-portal',
  imports: [EstadoContenido, RouterLink, TranslatePipe, VistaCalendario],
  templateUrl: './calendario.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalendarioPortalPagina extends PaginaCalendario {
  private readonly servicio = inject(CalendarioPortalService);

  protected pedir(rango: Rango) {
    return this.servicio.listar(rango);
  }
}
