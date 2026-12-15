import { HttpErrorResponse } from '@angular/common/http';
import { aErrorApi, esErrorApi } from './error-api';

const respuesta = (status: number, error: unknown) =>
  new HttpErrorResponse({ status, error, url: '/api/x' });

describe('aErrorApi', () => {
  it('sin respuesta del servidor es «sin conexión»', () => {
    expect(aErrorApi(respuesta(0, null))).toMatchObject({
      estado: 0,
      clave: 'errores.sin_conexion',
    });
  });

  it('usa el código estable del ProblemDetail', () => {
    expect(aErrorApi(respuesta(409, { error: 'conflicto', detail: 'versión 3' }))).toEqual({
      estado: 409,
      codigo: 'conflicto',
      clave: 'errores.conflicto',
      detalle: 'versión 3',
      campos: [],
      cuerpo: { error: 'conflicto', detail: 'versión 3' },
    });
  });

  it('conserva el cuerpo para los errores que traen más datos', () => {
    const informe = { conErrores: 1, errores: [] };
    const error = aErrorApi(respuesta(422, { error: 'importacion_con_errores', informe }));
    expect(error.clave).toBe('errores.importacion_con_errores');
    expect(error.cuerpo?.['informe']).toEqual(informe);
  });

  it('traduce los errores de subida de ficheros', () => {
    expect(aErrorApi(respuesta(413, { error: 'fichero_demasiado_grande' })).clave).toBe(
      'errores.fichero_demasiado_grande',
    );
    expect(aErrorApi(respuesta(422, { error: 'tipo_fichero_no_permitido' })).clave).toBe(
      'errores.tipo_fichero_no_permitido',
    );
  });

  it('un código desconocido o un cuerpo que no es JSON da un mensaje genérico', () => {
    expect(aErrorApi(respuesta(418, { error: 'otro' })).clave).toBe('errores.desconocido');
    expect(aErrorApi(respuesta(502, '<html>Bad gateway</html>')).clave).toBe('errores.desconocido');
  });

  it('descarta campos mal formados', () => {
    const campos = [{ campo: 'a', mensaje: 'b' }, { campo: 1 }, null, 'x'];
    expect(aErrorApi(respuesta(422, { error: 'validacion', campos })).campos).toEqual([
      { campo: 'a', mensaje: 'b' },
    ]);
  });

  it('reconoce un ErrorApi', () => {
    expect(esErrorApi(aErrorApi(respuesta(500, { error: 'error_interno' })))).toBe(true);
    expect(esErrorApi(new Error('x'))).toBe(false);
  });
});
