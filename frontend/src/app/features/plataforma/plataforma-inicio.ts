import { ChangeDetectionStrategy, Component } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { EstadoContenido } from '../../shared/estado-contenido/estado-contenido';

/** Página provisional del área; sus pantallas llegan en las épicas correspondientes. */
@Component({
  selector: 'mn-plataforma-inicio',
  imports: [EstadoContenido, TranslatePipe],
  templateUrl: './plataforma-inicio.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlataformaInicioPagina {}
