/** Utilidades de contraste WCAG 2.2 (criterio 1.4.3, nivel AA). */

/** Contraste mínimo AA para texto normal. */
export const CONTRASTE_MINIMO_AA = 4.5;

const HEX = /^#([0-9a-f]{6})$/i;

export function esColorHex(valor: string): boolean {
  return HEX.test(valor);
}

function canal(valor: number): number {
  const c = valor / 255;
  return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
}

/** Luminancia relativa de un color `#rrggbb`. */
export function luminancia(hex: string): number {
  const coincidencia = HEX.exec(hex);
  if (!coincidencia) throw new Error(`Color no válido: ${hex}`);
  const n = parseInt(coincidencia[1], 16);
  return (
    0.2126 * canal((n >> 16) & 0xff) + 0.7152 * canal((n >> 8) & 0xff) + 0.0722 * canal(n & 0xff)
  );
}

/** Relación de contraste entre dos colores, de 1 a 21. */
export function contraste(a: string, b: string): number {
  const [claro, oscuro] = [luminancia(a), luminancia(b)].sort((x, y) => y - x);
  return (claro + 0.05) / (oscuro + 0.05);
}

/** Texto blanco o casi negro, el que más contraste tenga sobre el fondo. */
export function textoSobre(fondo: string): string {
  return contraste(fondo, BLANCO) >= contraste(fondo, CASI_NEGRO) ? BLANCO : CASI_NEGRO;
}

export const BLANCO = '#ffffff';
export const CASI_NEGRO = '#1b1b1f';
