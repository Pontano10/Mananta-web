import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { RevisionModelo182 } from './donativos.service';
import { Modelo182Pagina, aniosModelo182 } from './modelo-182';

const API = '/api/donativos/modelo-182';

function revision(cambios: Partial<RevisionModelo182> = {}): RevisionModelo182 {
  return {
    anio: 2025,
    regimen: 'IGLESIA_CATOLICA',
    nifDeclarante: 'R1400001J',
    denominacion: 'Cofradía',
    declarados: [
      {
        donanteId: 'd1',
        nombre: 'Ana Pérez',
        nif: '*****678Z',
        naturaleza: 'FISICA',
        provincia: '14',
        dinerario: 300,
        especie: 0,
        porcentaje: 45,
        recurrente: true,
      },
    ],
    totalDinerario: 300,
    totalEspecie: 0,
    registros: 1,
    errores: [],
    avisos: [],
    generable: true,
    justificantePropuesto: '1822025000001',
    historial: [],
    ...cambios,
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function texto(f: ComponentFixture<unknown>): string {
  return (f.nativeElement as HTMLElement).textContent ?? '';
}

function boton(f: ComponentFixture<unknown>, clave: string): HTMLButtonElement | undefined {
  return Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
  ).find((b) => b.textContent?.includes(clave));
}

function escribir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const el = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(selector)!;
  el.value = valor;
  el.dispatchEvent(new Event('input'));
}

describe('Ayudas del modelo 182 (S42)', () => {
  it('ofrece los años desde 2024 hasta el actual', () => {
    expect(aniosModelo182('2026-12-22')).toEqual([2026, 2025, 2024]);
    expect(aniosModelo182('2024-03-01')).toEqual([2024]);
  });
});

describe('Modelo 182 (S42)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  const anioPorDefecto = aniosModelo182()[1] ?? aniosModelo182()[0];

  beforeEach(() => {
    permisos = ['DONATIVOS:EDITAR'];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  function pedir(r: RevisionModelo182): void {
    backend
      .expectOne((x) => x.url === API && x.params.get('anio') === String(anioPorDefecto))
      .flush(r);
  }

  it('muestra errores y no deja generar hasta corregirlos', async () => {
    const f = TestBed.createComponent(Modelo182Pagina);
    f.detectChanges();
    pedir(
      revision({
        generable: false,
        errores: [
          { codigo: 'sin_contacto', donanteId: null, nombre: null },
          { codigo: 'sin_codigo_postal', donanteId: 'd1', nombre: 'Ana Pérez' },
        ],
        avisos: [{ codigo: 'anio_en_curso', donanteId: null, nombre: null }],
      }),
    );
    await esperar(f);
    expect(texto(f)).toContain('donativos.modelo182.incidencia.sin_contacto');
    expect(texto(f)).toContain('donativos.modelo182.incidencia.sin_codigo_postal');
    expect(texto(f)).toContain('donativos.modelo182.incidencia.anio_en_curso');
    expect(texto(f)).toContain('Ana Pérez');
    expect(boton(f, 'donativos.modelo182.generar')!.disabled).toBe(true);
    // E10: el motivo va junto al botón y la incidencia del donante enlaza con su ficha.
    expect(texto(f)).toContain('donativos.modelo182.no_generable');
    expect(boton(f, 'donativos.modelo182.generar')!.getAttribute('aria-describedby')).toBe(
      'm182-no-generable',
    );
    const enlace = (f.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>('ul.error a')!;
    expect(enlace.getAttribute('href')).toContain('buscar=Ana');
  });

  it('genera el fichero con el justificante propuesto y recarga el historial', async () => {
    const f = TestBed.createComponent(Modelo182Pagina);
    f.detectChanges();
    pedir(revision());
    await esperar(f);
    const input = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formcontrolname="justificante"]',
    )!;
    expect(input.value).toBe('1822025000001');
    boton(f, 'donativos.modelo182.generar')!.click();
    const post = backend.expectOne(`${API}/${anioPorDefecto}/fichero`);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({
      justificante: '1822025000001',
      tipo: 'ORDINARIA',
      justificanteAnterior: null,
    });
    post.flush(new Blob(['1182'], { type: 'text/plain' }));
    await esperar(f);
    const generado = revision({
      justificantePropuesto: '1822025000002',
      historial: [
        {
          generado: '2026-01-15T09:30:00Z',
          justificante: '1822025000001',
          tipo: 'ORDINARIA',
          justificanteAnterior: null,
          registros: 1,
          importe: 300,
        },
      ],
      avisos: [{ codigo: 'ya_generado', donanteId: null, nombre: null }],
    });
    pedir(generado);
    await esperar(f);
    expect(texto(f)).toContain('donativos.modelo182.generado');
    expect(texto(f)).toContain('donativos.modelo182.historial');
    // Con un fichero ya generado, se propone una sustitutiva del último.
    const anterior = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formcontrolname="justificanteAnterior"]',
    )!;
    expect(anterior.value).toBe('1822025000001');
    // «Generar otra vez» rellena el formulario con esa línea (E10).
    expect(texto(f)).toContain('donativos.modelo182.historial_linea_uno');
    boton(f, 'donativos.modelo182.repetir')!.click();
    await esperar(f);
    const justificante = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formcontrolname="justificante"]',
    )!;
    expect(justificante.value).toBe('1822025000001');
    expect(
      (f.nativeElement as HTMLElement).querySelector(
        'input[formcontrolname="justificanteAnterior"]',
      ),
    ).toBeNull();
  });

  it('valida el justificante antes de enviar', async () => {
    const f = TestBed.createComponent(Modelo182Pagina);
    f.detectChanges();
    pedir(revision());
    await esperar(f);
    escribir(f, 'input[formcontrolname="justificante"]', '1832025000001');
    await esperar(f);
    boton(f, 'donativos.modelo182.generar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/${anioPorDefecto}/fichero`);
    expect(texto(f)).toContain('donativos.modelo182.justificante_no_valido');
  });

  it('muestra el error del servidor al generar', async () => {
    const f = TestBed.createComponent(Modelo182Pagina);
    f.detectChanges();
    pedir(revision());
    await esperar(f);
    boton(f, 'donativos.modelo182.generar')!.click();
    backend.expectOne(`${API}/${anioPorDefecto}/fichero`).flush(
      new Blob([JSON.stringify({ error: 'modelo182_con_errores' })], {
        type: 'application/json',
      }),
      { status: 422, statusText: 'Unprocessable' },
    );
    await esperar(f);
    expect(texto(f)).toContain('errores.modelo182_con_errores');
  });

  it('con solo VER se revisa pero no se genera', async () => {
    permisos = ['DONATIVOS:VER'];
    const f = TestBed.createComponent(Modelo182Pagina);
    f.detectChanges();
    pedir(revision());
    await esperar(f);
    expect(texto(f)).toContain('Ana Pérez');
    expect(texto(f)).toContain('donativos.modelo182.sin_permiso_generar');
    expect(boton(f, 'donativos.modelo182.generar')).toBeUndefined();
  });

  it('sin donativos muestra el estado vacío', async () => {
    const f = TestBed.createComponent(Modelo182Pagina);
    f.detectChanges();
    pedir(
      revision({
        declarados: [],
        generable: false,
        errores: [{ codigo: 'sin_donativos', donanteId: null, nombre: null }],
      }),
    );
    await esperar(f);
    expect(texto(f)).toContain('donativos.modelo182.vacio');
  });
});
