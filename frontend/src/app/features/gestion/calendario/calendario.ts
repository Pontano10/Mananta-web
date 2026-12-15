import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Rango } from '../../../shared/calendario/calendario';
import { PaginaCalendario } from '../../../shared/calendario/pagina-calendario';
import { VistaCalendario } from '../../../shared/calendario/vista-calendario';
import { EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CalendarioService } from './calendario.service';

/** Calendario de la entidad en Gestión (S22): todos los eventos, también los «solo cargos». */
@Component({
  selector: 'mn-calendario-gestion',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe, VistaCalendario],
  templateUrl: './calendario.html',
  styleUrl: './calendario.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalendarioGestionPagina extends PaginaCalendario {
  private readonly servicio = inject(CalendarioService);
  private readonly sesion = inject(SesionService);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CALENDARIO:EDITAR');
  });

  protected pedir(rango: Rango) {
    return this.servicio.listar(rango);
  }
}
