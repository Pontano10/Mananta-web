import { FormControl } from '@angular/forms';
import { dniValido, esDniONieValido, esIbanValido, ibanValido } from './validadores';

// Identificadores inventados o de ejemplo público, nunca de personas reales.
describe('validadores del censo', () => {
  it('acepta DNI y NIE con su letra, con puntos, guiones y minúsculas', () => {
    for (const doc of ['12345678Z', '12.345.678-z', 'x1234567l', 'Y 1234567 X']) {
      expect(esDniONieValido(doc)).toBe(true);
    }
  });

  it('rechaza una letra equivocada, un CIF o un texto cualquiera', () => {
    for (const doc of ['12345678A', 'B76543214', 'X1234567A', 'hola', '']) {
      expect(esDniONieValido(doc)).toBe(false);
    }
  });

  it('valida el IBAN por sus dígitos de control y la longitud española', () => {
    expect(esIbanValido('ES91 2100 0418 4502 0005 1332')).toBe(true);
    expect(esIbanValido('DE89370400440532013000')).toBe(true);
    expect(esIbanValido('ES9121000418450200051333')).toBe(false);
    expect(esIbanValido('ES912100041845020005133')).toBe(false);
  });

  it('los validadores dejan pasar el campo vacío', () => {
    expect(dniValido(new FormControl(''))).toBeNull();
    expect(ibanValido(new FormControl(null))).toBeNull();
    expect(dniValido(new FormControl('12345678A'))).toEqual({ dni: true });
    expect(ibanValido(new FormControl('ES00'))).toEqual({ iban: true });
  });
});
