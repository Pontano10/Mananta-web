import { DOCUMENT, Injectable, inject } from '@angular/core';
import { CONTRASTE_MINIMO_AA, contraste, esColorHex, textoSobre } from './contraste';

/** Colores de marca de una entidad (los configura en S10). */
export interface ColoresEntidad {
  primario: string;
  secundario: string;
}

/** Colores de Mananta, usados mientras no haya entidad o si los de la entidad no son legibles. */
export const COLORES_POR_DEFECTO: ColoresEntidad = { primario: '#6b1d2e', secundario: '#7a5300' };

/**
 * Aplica los colores de la entidad como variables CSS (`--color-primario`, `--color-secundario` y
 * su color de texto). Un color que no alcance el contraste AA con su texto se sustituye por el de
 * Mananta: la marca nunca puede dejar un botón ilegible.
 */
@Injectable({ providedIn: 'root' })
export class TemaService {
  private readonly raiz = inject(DOCUMENT).documentElement;

  aplicar(colores: Partial<ColoresEntidad> | null = null): ColoresEntidad {
    const efectivos: ColoresEntidad = {
      primario: this.legible(colores?.primario) ?? COLORES_POR_DEFECTO.primario,
      secundario: this.legible(colores?.secundario) ?? COLORES_POR_DEFECTO.secundario,
    };
    this.raiz.style.setProperty('--color-primario', efectivos.primario);
    this.raiz.style.setProperty('--color-sobre-primario', textoSobre(efectivos.primario));
    this.raiz.style.setProperty('--color-secundario', efectivos.secundario);
    this.raiz.style.setProperty('--color-sobre-secundario', textoSobre(efectivos.secundario));
    return efectivos;
  }

  private legible(color: string | undefined): string | null {
    if (!color || !esColorHex(color)) return null;
    return contraste(color, textoSobre(color)) >= CONTRASTE_MINIMO_AA ? color.toLowerCase() : null;
  }
}
