import { DOCUMENT, Injectable, inject } from '@angular/core';

/** Dirección del BFF que inicia el login con auth-server (Spring Security, registro `auth`). */
export const URL_LOGIN = '/oauth2/authorization/auth';

/**
 * Navegación fuera de la aplicación Angular (login del BFF). Aislada en un servicio para poder
 * sustituirla en las pruebas: una navegación real de la página no se puede probar en jsdom.
 */
@Injectable({ providedIn: 'root' })
export class Navegador {
  private readonly documento = inject(DOCUMENT);

  irALogin(): void {
    this.documento.location.assign(URL_LOGIN);
  }
}
