import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';

/** Enlaces entre las tres pantallas de Donativos (S41). */
@Component({
  selector: 'mn-navegacion-donativos',
  imports: [RouterLink, RouterLinkActive, TranslatePipe],
  templateUrl: './navegacion.html',
  styleUrl: './donativos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NavegacionDonativos {}
