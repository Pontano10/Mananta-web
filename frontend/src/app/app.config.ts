import {
  provideHttpClient,
  withFetch,
  withInterceptors,
  withXsrfConfiguration,
} from '@angular/common/http';
import {
  ApplicationConfig,
  effect,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import {
  RedirectCommand,
  Router,
  TitleStrategy,
  provideRouter,
  withComponentInputBinding,
  withNavigationErrorHandler,
} from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { routes } from './app.routes';
import { credencialesInterceptor, erroresInterceptor } from './core/api/interceptores';
import { IDIOMA_POR_DEFECTO, IdiomaService, cargadorTraducciones } from './core/i18n/idioma';
import { TituloTraducido } from './core/navegacion/titulo';
import { SesionService } from './core/sesion/sesion.service';
import { TemaService } from './core/tema/tema.service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(
      routes,
      withComponentInputBinding(),
      // Un fallo al cargar un área (p. ej. sin conexión) lleva a la página de error genérica.
      withNavigationErrorHandler(() => new RedirectCommand(inject(Router).parseUrl('/error'))),
    ),
    { provide: TitleStrategy, useClass: TituloTraducido },
    provideHttpClient(
      withFetch(),
      // CSRF nativo de Angular con los nombres de Spring Security: cookie XSRF-TOKEN → cabecera
      // X-XSRF-TOKEN en POST/PUT/PATCH/DELETE hacia el mismo origen (nunca en GET ni a otro dominio).
      withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
      withInterceptors([credencialesInterceptor, erroresInterceptor]),
    ),
    provideTranslateService({
      loader: cargadorTraducciones,
      lang: IDIOMA_POR_DEFECTO,
      fallbackLang: IDIOMA_POR_DEFECTO,
    }),
    provideAppInitializer(async () => {
      const tema = inject(TemaService);
      const sesion = inject(SesionService);
      // Colores de la entidad activa (S10): se vuelven a aplicar al cargar la sesión, al cambiar de
      // entidad y al guardar la configuración. Sin entidad, los de Mananta.
      effect(() => {
        const entidad = sesion.entidadActiva();
        tema.aplicar(
          entidad
            ? {
                primario: entidad.colorPrimario ?? undefined,
                secundario: entidad.colorSecundario ?? undefined,
              }
            : null,
        );
      });
      // Textos antes de pintar (sin claves a la vista); la sesión se pide en paralelo.
      void sesion.asegurarCargada();
      await inject(IdiomaService).usar(IDIOMA_POR_DEFECTO);
    }),
  ],
};
