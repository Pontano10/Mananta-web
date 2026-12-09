import { TestBed } from '@angular/core/testing';
import { BLANCO, CASI_NEGRO, CONTRASTE_MINIMO_AA, contraste, textoSobre } from './contraste';
import { COLORES_POR_DEFECTO, TemaService } from './tema.service';

describe('Contraste WCAG', () => {
  it('calcula la relación de contraste', () => {
    expect(contraste('#ffffff', '#000000')).toBeCloseTo(21, 5);
    expect(contraste('#777777', '#ffffff')).toBeCloseTo(4.48, 2);
    expect(contraste('#123456', '#123456')).toBe(1);
  });

  it('los colores por defecto cumplen AA con su texto y con el fondo', () => {
    for (const color of Object.values(COLORES_POR_DEFECTO)) {
      expect(contraste(color, textoSobre(color))).toBeGreaterThanOrEqual(CONTRASTE_MINIMO_AA);
      // Enlaces y bordes de foco en color primario sobre fondo blanco.
      expect(contraste(color, BLANCO)).toBeGreaterThanOrEqual(CONTRASTE_MINIMO_AA);
    }
    expect(contraste(CASI_NEGRO, BLANCO)).toBeGreaterThanOrEqual(CONTRASTE_MINIMO_AA);
  });
});

describe('TemaService', () => {
  const variable = (nombre: string) => document.documentElement.style.getPropertyValue(nombre);

  it('aplica los colores por defecto como variables CSS', () => {
    TestBed.inject(TemaService).aplicar();
    expect(variable('--color-primario')).toBe(COLORES_POR_DEFECTO.primario);
    expect(variable('--color-sobre-primario')).toBe(BLANCO);
    expect(variable('--color-secundario')).toBe(COLORES_POR_DEFECTO.secundario);
  });

  it('aplica los colores de la entidad y elige el texto legible', () => {
    const efectivos = TestBed.inject(TemaService).aplicar({
      primario: '#0B5394',
      secundario: '#f4c430',
    });
    expect(efectivos).toEqual({ primario: '#0b5394', secundario: '#f4c430' });
    expect(variable('--color-sobre-primario')).toBe(BLANCO);
    expect(variable('--color-sobre-secundario')).toBe(CASI_NEGRO);
  });

  it('sustituye por los de Mananta los colores ilegibles o no válidos', () => {
    // #808080 no llega a 4,5:1 ni con texto blanco ni con texto oscuro.
    const efectivos = TestBed.inject(TemaService).aplicar({
      primario: '#808080',
      secundario: 'rojo',
    });
    expect(efectivos).toEqual(COLORES_POR_DEFECTO);
  });
});
