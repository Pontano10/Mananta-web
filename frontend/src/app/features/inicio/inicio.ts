import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../core/sesion/sesion.service';

/** Inicio provisional: se sustituye por el panel de cada perfil en sus slices. */
@Component({
  selector: 'mn-inicio',
  imports: [TranslatePipe],
  templateUrl: './inicio.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InicioPagina {
  protected readonly sesion = inject(SesionService);
}
