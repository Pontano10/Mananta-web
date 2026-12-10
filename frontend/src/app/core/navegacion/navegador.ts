import { DOCUMENT, Injectable, inject } from '@angular/core';

/** Dirección del BFF que inicia el login con auth-server (Spring Security, registro `auth`). */
export const URL_LOGIN = '/oauth2/authorization/auth';

/**
 * Navegación fuera de la aplicación Angular (login del BFF y cierre de sesión en auth-server).
 * Aislada en un servicio para poder sustituirla en las pruebas: una navegación real de la página no
 * se puede probar en jsdom.
 */
@Injectable({ providedIn: 'root' })
export class Navegador {
  private readonly documento = inject(DOCUMENT);

  irALogin(): void {
    this.documento.location.assign(URL_LOGIN);
  }

  /**
   * Navega a una dirección `http(s)` (o relativa) que da el backend. Cualquier otro esquema
   * (`javascript:`, `data:`…) se descarta y lleva al inicio.
   */
  ir(url: string): void {
    this.documento.location.assign(esNavegable(url, this.documento.location.origin) ? url : '/');
  }
}

/** `true` si la dirección es relativa o `http(s)`. */
export function esNavegable(url: string, origen: string): boolean {
  try {
    const destino = new URL(url, origen);
    return destino.protocol === 'https:' || destino.protocol === 'http:';
  } catch {
    return false;
  }
}
