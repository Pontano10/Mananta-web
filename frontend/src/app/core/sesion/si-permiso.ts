import { Directive, TemplateRef, ViewContainerRef, effect, inject, input } from '@angular/core';
import { SesionService } from './sesion.service';

/**
 * Muestra su contenido solo si la persona tiene el permiso: `*mnSiPermiso="'TESORERIA:VER'"`.
 * Es una ayuda de interfaz: la autorización la decide siempre el backend.
 */
@Directive({ selector: '[mnSiPermiso]' })
export class SiPermiso {
  private readonly plantilla = inject(TemplateRef<unknown>);
  private readonly contenedor = inject(ViewContainerRef);
  private readonly sesion = inject(SesionService);
  private visible = false;

  readonly mnSiPermiso = input.required<string>();

  constructor() {
    effect(() => {
      // Lee el signal de la sesión para reaccionar cuando cambie (carga o cambio de entidad).
      this.sesion.yo();
      const mostrar = this.sesion.tienePermiso(this.mnSiPermiso());
      if (mostrar && !this.visible) this.contenedor.createEmbeddedView(this.plantilla);
      if (!mostrar && this.visible) this.contenedor.clear();
      this.visible = mostrar;
    });
  }
}
