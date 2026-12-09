import { DOCUMENT, Injectable, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { provideTranslateHttpLoader } from '@ngx-translate/http-loader';
import { firstValueFrom } from 'rxjs';

/** Idioma de la interfaz. Los textos viven en `public/i18n/<idioma>.json`. */
export const IDIOMA_POR_DEFECTO = 'es';

/**
 * Las traducciones se leen en tiempo de ejecución como ficheros estáticos: añadir o corregir un
 * idioma no exige recompilar. `useHttpBackend` evita los interceptores de la API (no son la API) y
 * `failOnError` hace visible un fichero que falta en lugar de mostrar claves sueltas sin avisar.
 */
export const cargadorTraducciones = provideTranslateHttpLoader({
  prefix: '/i18n/',
  suffix: '.json',
  useHttpBackend: true,
  failOnError: true,
});

/** Cambia el idioma de la interfaz y el atributo `lang` del documento (lectores de pantalla). */
@Injectable({ providedIn: 'root' })
export class IdiomaService {
  private readonly traductor = inject(TranslateService);
  private readonly documento = inject(DOCUMENT);

  async usar(idioma: string): Promise<void> {
    await firstValueFrom(this.traductor.use(idioma));
    this.documento.documentElement.lang = idioma;
  }
}
