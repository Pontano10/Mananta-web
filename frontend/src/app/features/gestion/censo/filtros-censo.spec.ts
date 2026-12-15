import { convertToParamMap } from '@angular/router';
import {
  FILTROS_POR_DEFECTO,
  FiltrosCenso,
  avanzadosActivos,
  filtrosAApi,
  filtrosAUrl,
  filtrosDeUrl,
  rangoIncoherente,
  sinFiltro,
  textoRango,
} from './filtros-censo';

const COMPLETOS: FiltrosCenso = {
  buscar: ' ruiz ',
  estado: 'TODOS',
  orden: 'ANTIGUEDAD',
  categoria: 'c1',
  antiguedadDesde: 25,
  antiguedadHasta: null,
  edadDesde: 0,
  edadHasta: 80,
  acceso: 'CON_ACCESO',
};

describe('filtros del censo', () => {
  it('la URL ida y vuelta conserva los filtros y omite los valores por defecto', () => {
    const url = filtrosAUrl(COMPLETOS);
    expect(url).toEqual({
      buscar: 'ruiz',
      estado: 'TODOS',
      orden: 'ANTIGUEDAD',
      categoria: 'c1',
      antiguedadDesde: '25',
      edadDesde: '0',
      edadHasta: '80',
      acceso: 'CON_ACCESO',
    });
    expect(filtrosDeUrl(convertToParamMap(url))).toEqual({ ...COMPLETOS, buscar: 'ruiz' });
    expect(filtrosAUrl(FILTROS_POR_DEFECTO)).toEqual({});
  });

  it('lo que no se entiende en la URL toma el valor por defecto', () => {
    const filtros = filtrosDeUrl(
      convertToParamMap({
        estado: 'OTRO',
        orden: '1',
        edadDesde: '-3',
        edadHasta: '121',
        antiguedadDesde: 'diez',
        acceso: 'x',
      }),
    );
    expect(filtros).toEqual(FILTROS_POR_DEFECTO);
  });

  it('a la API van todos los filtros con valor', () => {
    const params = filtrosAApi(COMPLETOS);
    expect(params.get('estado')).toBe('TODOS');
    expect(params.get('buscar')).toBe('ruiz');
    expect(params.get('edadDesde')).toBe('0');
    expect(params.has('antiguedadHasta')).toBe(false);
    const basicos = filtrosAApi(FILTROS_POR_DEFECTO);
    expect(basicos.keys()).toEqual(['estado', 'orden']);
  });

  it('los avanzados en uso se pueden quitar uno a uno', () => {
    expect(avanzadosActivos(COMPLETOS)).toEqual(['antiguedad', 'edad', 'acceso']);
    expect(avanzadosActivos(sinFiltro(COMPLETOS, 'edad'))).toEqual(['antiguedad', 'acceso']);
    expect(sinFiltro(COMPLETOS, 'acceso').acceso).toBe('TODOS');
    expect(sinFiltro(COMPLETOS, 'antiguedad').antiguedadDesde).toBeNull();
    expect(avanzadosActivos(FILTROS_POR_DEFECTO)).toEqual([]);
  });

  it('resume cada rango con su texto', () => {
    expect(textoRango(65, 80)).toEqual({
      clave: 'censo.avanzado.rango.entre',
      params: { desde: 65, hasta: 80 },
    });
    expect(textoRango(18, 18).clave).toBe('censo.avanzado.rango.exacto');
    expect(textoRango(65, null).clave).toBe('censo.avanzado.rango.desde');
    expect(textoRango(null, 30).clave).toBe('censo.avanzado.rango.hasta');
  });

  it('detecta un «hasta» menor que «desde»', () => {
    expect(rangoIncoherente(COMPLETOS)).toBeNull();
    expect(rangoIncoherente({ ...COMPLETOS, antiguedadHasta: 10 })).toBe('antiguedad');
    expect(rangoIncoherente({ ...COMPLETOS, edadDesde: 90 })).toBe('edad');
  });
});
