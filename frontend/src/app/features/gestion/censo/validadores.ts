import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

const LETRAS_DNI = 'TRWAGMYFPDXBNJZSQVHLCKE';

/** Sin espacios, guiones ni puntos y en mayúsculas (como lo guarda el backend). */
export function normalizarDocumento(valor: string): string {
  return valor.replace(/[\s.-]/g, '').toUpperCase();
}

/** DNI o NIE con su letra correcta. El backend lo vuelve a comprobar. */
export function esDniONieValido(valor: string): boolean {
  const doc = normalizarDocumento(valor);
  let numero: string;
  if (/^[0-9]{8}[A-Z]$/.test(doc)) {
    numero = doc.slice(0, 8);
  } else if (/^[XYZ][0-9]{7}[A-Z]$/.test(doc)) {
    numero = 'XYZ'.indexOf(doc[0]) + doc.slice(1, 8);
  } else {
    return false;
  }
  return LETRAS_DNI[Number(numero) % 23] === doc[8];
}

/** IBAN con formato ISO 13616 y dígitos de control (mod 97). */
export function esIbanValido(valor: string): boolean {
  const iban = valor.replace(/[\s-]/g, '').toUpperCase();
  if (!/^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$/.test(iban)) return false;
  if (iban.startsWith('ES') && iban.length !== 24) return false;
  const reordenado = iban.slice(4) + iban.slice(0, 4);
  let resto = 0;
  for (const c of reordenado) {
    const trozo = /[0-9]/.test(c) ? c : String(c.charCodeAt(0) - 55);
    for (const d of trozo) resto = (resto * 10 + Number(d)) % 97;
  }
  return resto === 1;
}

export const dniValido: ValidatorFn = (control: AbstractControl): ValidationErrors | null => {
  const valor = String(control.value ?? '').trim();
  return !valor || esDniONieValido(valor) ? null : { dni: true };
};

export const ibanValido: ValidatorFn = (control: AbstractControl): ValidationErrors | null => {
  const valor = String(control.value ?? '').trim();
  return !valor || esIbanValido(valor) ? null : { iban: true };
};
