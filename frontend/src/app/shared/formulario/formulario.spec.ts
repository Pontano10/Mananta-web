import { FormControl } from '@angular/forms';
import { aplicarErroresServidor, colorAccesible, textoONulo } from './formulario';

describe('validaciones del formulario de entidad', () => {
  it('colorAccesible admite vacío y colores oscuros, y rechaza los claros o mal escritos', () => {
    expect(colorAccesible(new FormControl(''))).toBeNull();
    expect(colorAccesible(new FormControl('#1F4E79'))).toBeNull();
    expect(colorAccesible(new FormControl('#767676'))).toBeNull();
    expect(colorAccesible(new FormControl('#777777'))).toEqual({ contraste: true });
    expect(colorAccesible(new FormControl('#FFFF00'))).toEqual({ contraste: true });
    expect(colorAccesible(new FormControl('azul'))).toEqual({ formatoColor: true });
  });

  it('textoONulo recorta y convierte el vacío en null', () => {
    expect(textoONulo('  Puente Genil ')).toBe('Puente Genil');
    expect(textoONulo('   ')).toBeNull();
    expect(textoONulo(null)).toBeNull();
  });

  it('reparte los errores del servidor entre los campos y devuelve los sueltos', () => {
    const cif = new FormControl('X');
    const sueltos = aplicarErroresServidor(
      [
        { campo: 'datos.cif', mensaje: 'No es un NIF o CIF válido.' },
        { campo: 'otro', mensaje: 'Sin campo' },
      ],
      (nombre) => (nombre === 'cif' ? cif : null),
    );

    expect(cif.errors).toEqual({ servidor: 'No es un NIF o CIF válido.' });
    expect(cif.touched).toBe(true);
    expect(sueltos).toEqual([{ campo: 'otro', mensaje: 'Sin campo' }]);
  });
});
