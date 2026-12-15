import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  SecurityContext,
  effect,
  inject,
  input,
} from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';

/**
 * Muestra texto con formato (S21: tablón; más adelante, actas). Es el único sitio de la aplicación que
 * pinta HTML: las plantillas no usan `[innerHTML]` (lo prohíbe `comprobar-textos`). El HTML ya llega
 * saneado por el servidor con lista blanca y aquí se vuelve a pasar por el saneador de Angular.
 */
@Component({
  selector: 'mn-texto-formato',
  templateUrl: './texto-formato.html',
  styleUrl: './texto-formato.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TextoFormato {
  private readonly elemento = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly saneador = inject(DomSanitizer);

  readonly html = input<string | null>('');

  constructor() {
    effect(() => {
      this.elemento.nativeElement.innerHTML =
        this.saneador.sanitize(SecurityContext.HTML, this.html() ?? '') ?? '';
    });
  }
}
