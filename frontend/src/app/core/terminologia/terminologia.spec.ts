import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { SesionService } from '../sesion/sesion.service';
import { TerminoPipe, TerminologiaService } from './terminologia';

describe('TerminologiaService y pipe termino', () => {
  const entidadActiva = signal<{ tipo: string; nombreSede?: string | null } | null>(null);

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideTranslateService({ lang: 'es' }),
        { provide: SesionService, useValue: { entidadActiva } },
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      termino: {
        sede: { CORPORACION: 'cuartel', COFRADIA: 'casa hermandad', GENERICO: 'sede' },
        presidencia: {
          CORPORACION: 'Presidencia',
          COFRADIA: 'Cofrade Mayor',
          GENERICO: 'Presidencia',
        },
      },
    });
    TestBed.inject(TranslateService).use('es');
  });

  const texto = (...args: Parameters<TerminologiaService['texto']>) =>
    TestBed.inject(TerminologiaService).texto(...args);

  it('la misma clave dice «cuartel» en una corporación y «casa hermandad» en una cofradía', () => {
    entidadActiva.set({ tipo: 'CORPORACION' });
    expect(texto('sede')).toBe('cuartel');
    expect(texto('presidencia')).toBe('Presidencia');

    entidadActiva.set({ tipo: 'COFRADIA' });
    expect(texto('sede')).toBe('casa hermandad');
    expect(texto('presidencia')).toBe('Cofrade Mayor');
  });

  it('usa el nombre propio de la sede salvo que se pida el del tipo', () => {
    entidadActiva.set({ tipo: 'CORPORACION', nombreSede: 'Cuartel de la Calle Aguilar' });
    expect(texto('sede')).toBe('Cuartel de la Calle Aguilar');
    expect(texto('sede', { delTipo: true })).toBe('cuartel');
    expect(texto('presidencia')).toBe('Presidencia');
  });

  it('un nombre propio en blanco no cuenta', () => {
    entidadActiva.set({ tipo: 'COFRADIA', nombreSede: '  ' });
    expect(texto('sede')).toBe('casa hermandad');
  });

  it('sin entidad activa usa el término genérico y puede empezar en mayúscula', () => {
    entidadActiva.set(null);
    expect(texto('sede')).toBe('sede');
    entidadActiva.set({ tipo: 'COFRADIA' });
    expect(texto('sede', { mayuscula: true })).toBe('Casa hermandad');
  });

  it('el pipe delega en el servicio', () => {
    entidadActiva.set({ tipo: 'CORPORACION' });
    const pipe = TestBed.runInInjectionContext(() => new TerminoPipe());
    expect(pipe.transform('sede', { mayuscula: true })).toBe('Cuartel');
  });
});
