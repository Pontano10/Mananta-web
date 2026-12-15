import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../../core/sesion/sesion.service';
import { ListaCatalogo } from '../catalogos/lista-catalogo';

/**
 * Categorías de cuota de la entidad (S17): Adulto, Menor, Jubilado… Son datos del censo: se editan con
 * `CENSO:EDITAR`. Siempre hay una por defecto, que se propone en las altas. Los importes llegan con
 * las cuotas (S27).
 */
@Component({
  selector: 'mn-categorias-cuota',
  imports: [ListaCatalogo, RouterLink, TranslatePipe],
  templateUrl: './categorias-cuota.html',
  styleUrl: '../catalogos/catalogos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CategoriasCuotaPagina {
  private readonly sesion = inject(SesionService);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:EDITAR');
  });
}
