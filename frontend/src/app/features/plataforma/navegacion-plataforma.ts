import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';

/** Pestañas del área de plataforma: entidades, planes, suscripciones (S38) y cobros (S39). */
@Component({
  selector: 'mn-navegacion-plataforma',
  imports: [RouterLink, RouterLinkActive, TranslatePipe],
  templateUrl: './navegacion-plataforma.html',
  styleUrl: './navegacion-plataforma.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NavegacionPlataforma {
  protected readonly pestanas = [
    { ruta: '/plataforma/entidades', clave: 'plataforma.entidades.titulo' },
    { ruta: '/plataforma/planes', clave: 'plataforma.planes.titulo' },
    { ruta: '/plataforma/suscripciones', clave: 'plataforma.suscripciones.titulo' },
    { ruta: '/plataforma/cobros', clave: 'plataforma.cobros.titulo' },
  ];
}
