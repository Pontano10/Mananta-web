import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../../core/sesion/sesion.service';
import { TerminoPipe } from '../../../core/terminologia/terminologia';
import { ListaCatalogo } from './lista-catalogo';

/**
 * Cargos y actos propios de la entidad (S11). Empiezan con los del tipo de entidad y el Administrador
 * los adapta. Los permisos de cada cargo se ponen en la matriz de permisos (S12).
 */
@Component({
  selector: 'mn-catalogos',
  imports: [ListaCatalogo, TerminoPipe, TranslatePipe],
  templateUrl: './catalogos.html',
  styleUrl: './catalogos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CatalogosPagina {
  private readonly sesion = inject(SesionService);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CONFIGURACION:EDITAR');
  });
}
