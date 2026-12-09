import { Injectable, inject } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { RouterStateSnapshot, TitleStrategy } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';

/**
 * El `title` de cada ruta es una clave de traducción; el título del documento queda
 * «<página> · Mananta» (WCAG 2.4.2: cada página tiene un título que la describe).
 */
@Injectable()
export class TituloTraducido extends TitleStrategy {
  private readonly titulo = inject(Title);
  private readonly traductor = inject(TranslateService);

  override updateTitle(estado: RouterStateSnapshot): void {
    const clave = this.buildTitle(estado);
    const app = this.traductor.instant('app.nombre');
    this.titulo.setTitle(clave ? `${this.traductor.instant(clave)} · ${app}` : app);
  }
}
