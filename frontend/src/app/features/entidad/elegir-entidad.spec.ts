import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { SesionService } from '../../core/sesion/sesion.service';
import { Yo } from '../../core/sesion/yo';
import { ElegirEntidadPagina } from './elegir-entidad';

const DE_DOS: Yo = {
  usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
  superAdmin: false,
  entidadActiva: null,
  entidades: [
    { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' },
    { id: 'e2', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' },
  ],
  permisos: [],
  modulos: [],
};

describe('ElegirEntidadPagina', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      entidad: {
        elegir_titulo: 'Elige tu entidad',
        sin_entidades: 'Todavía no perteneces a ninguna entidad.',
        activa: 'Entidad actual',
        tipo: { CORPORACION: 'Corporación bíblica', COFRADIA: 'Cofradía' },
      },
      errores: { entidad_suspendida: 'Esta entidad está suspendida.' },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function crear(yo: Yo) {
    const carga = TestBed.inject(SesionService).asegurarCargada();
    backend.expectOne('/api/yo').flush(yo);
    await carga;
    const fixture = TestBed.createComponent(ElegirEntidadPagina);
    await fixture.whenStable();
    return fixture;
  }

  const botones = (raiz: HTMLElement) => [
    ...raiz.querySelectorAll<HTMLButtonElement>('button.entidad'),
  ];

  it('lista las entidades con su tipo y marca la actual', async () => {
    const fixture = await crear({ ...DE_DOS, entidadActiva: DE_DOS.entidades[1] });
    const lista = botones(fixture.nativeElement);

    expect(fixture.nativeElement.querySelector('h1').textContent).toContain('Elige tu entidad');
    const texto = (b: HTMLElement, clase: string) => b.querySelector(clase)?.textContent?.trim();
    expect(lista.map((b) => texto(b, '.nombre'))).toEqual([
      'Corporación Los Apóstoles',
      'Cofradía del Silencio',
    ]);
    expect(lista.map((b) => texto(b, '.tipo'))).toEqual(['Corporación bíblica', 'Cofradía']);
    expect(texto(lista[0], '.activa')).toBeUndefined();
    expect(texto(lista[1], '.activa')).toBe('Entidad actual');
    expect(lista[1].getAttribute('aria-current')).toBe('true');
  });

  it('al elegir cambia la entidad activa y va al inicio', async () => {
    const fixture = await crear(DE_DOS);
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    botones(fixture.nativeElement)[1].click();
    backend
      .expectOne('/api/yo/entidad-activa')
      .flush({ ...DE_DOS, entidadActiva: DE_DOS.entidades[1] });
    await fixture.whenStable();

    expect(TestBed.inject(SesionService).entidadActiva()?.id).toBe('e2');
    expect(navegar).toHaveBeenCalledWith('/');
  });

  it('si falla, avisa y recarga la lista', async () => {
    const fixture = await crear(DE_DOS);

    botones(fixture.nativeElement)[1].click();
    backend
      .expectOne('/api/yo/entidad-activa')
      .flush({ error: 'entidad_suspendida' }, { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();
    backend.expectOne('/api/yo').flush({ ...DE_DOS, entidades: [DE_DOS.entidades[0]] });
    await vi.waitFor(async () => {
      await fixture.whenStable();
      expect(botones(fixture.nativeElement)).toHaveLength(1);
    });

    expect(fixture.nativeElement.querySelector('[role="alert"]').textContent).toContain(
      'Esta entidad está suspendida.',
    );
    expect(botones(fixture.nativeElement)).toHaveLength(1);
  });

  it('sin entidades lo explica', async () => {
    const fixture = await crear({ ...DE_DOS, entidades: [] });

    expect(fixture.nativeElement.textContent).toContain('Todavía no perteneces a ninguna entidad.');
    expect(botones(fixture.nativeElement)).toHaveLength(0);
  });
});
