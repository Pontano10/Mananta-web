import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { EstadoContenido } from '../../shared/estado-contenido/estado-contenido';

/** Módulo opcional activado cuyas pantallas aún no existen (S10). */
@Component({
  selector: 'mn-modulo-en-preparacion',
  imports: [EstadoContenido, TranslatePipe],
  templateUrl: './modulo-en-preparacion.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ModuloEnPreparacionPagina {
  /** Viene de `data.modulo` de la ruta. */
  readonly modulo = input.required<string>();
}
