import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';
import { CONTRASTE_MINIMO_AA, BLANCO, contraste, esColorHex } from '../../../core/tema/contraste';
import { CampoInvalido } from '../../../core/api/error-api';

/**
 * Color `#rrggbb` sobre el que el texto blanco se lee bien (WCAG 2.2 AA). El backend lo vuelve a
 * comprobar; aquí solo se avisa antes de enviar.
 */
export const colorAccesible: ValidatorFn = (control: AbstractControl): ValidationErrors | null => {
  const valor = String(control.value ?? '').trim();
  if (!valor) return null;
  if (!esColorHex(valor)) return { formatoColor: true };
  return contraste(valor, BLANCO) >= CONTRASTE_MINIMO_AA ? null : { contraste: true };
};

/** Texto recortado o `null` si queda vacío. */
export function textoONulo(valor: string | null | undefined): string | null {
  const limpio = (valor ?? '').trim();
  return limpio === '' ? null : limpio;
}

/**
 * Reparte los campos no válidos que devuelve el backend entre los controles del formulario
 * (`datos.cif` → `cif`). Devuelve los que no corresponden a ningún control.
 */
export function aplicarErroresServidor(
  campos: CampoInvalido[],
  control: (nombre: string) => AbstractControl | null,
): CampoInvalido[] {
  const sueltos: CampoInvalido[] = [];
  for (const campo of campos) {
    const nombre = campo.campo.replace(/^datos\./, '');
    const destino = control(nombre);
    if (destino) {
      destino.setErrors({ ...(destino.errors ?? {}), servidor: campo.mensaje });
      destino.markAsTouched();
    } else {
      sueltos.push(campo);
    }
  }
  return sueltos;
}
