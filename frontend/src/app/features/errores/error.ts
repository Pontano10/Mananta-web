import { ChangeDetectionStrategy, Component, DOCUMENT, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';

/** Error genérico (p. ej. no se pudo cargar una parte de la aplicación). */
@Component({
  selector: 'mn-error',
  imports: [MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './error.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ErrorPagina {
  private readonly documento = inject(DOCUMENT);

  protected recargar(): void {
    this.documento.location.assign('/');
  }
}
