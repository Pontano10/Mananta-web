import { Directive, ElementRef, afterNextRender, inject } from '@angular/core';

/**
 * Lleva el foco (y la vista) al elemento en cuanto aparece: el título de un bloque que se abre o un mensaje de error
 * junto a la acción. Así quien usa lector de pantalla o el móvil no se queda con el foco en un botón que ya no está
 * ni con un aviso fuera de la pantalla. El elemento necesita `tabindex="-1"` si no es enfocable por sí mismo.
 */
@Directive({ selector: '[mnEnfocar]' })
export class Enfocar {
  constructor() {
    const elemento = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    afterNextRender(() => {
      elemento.focus({ preventScroll: true });
      elemento.scrollIntoView?.({ block: 'nearest' });
    });
  }
}
