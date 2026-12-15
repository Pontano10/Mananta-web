import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { ListadosCensoPagina } from './listados-censo';
import { RecuentoCenso } from './listados.service';

const RECUENTO = '/api/censo/recuento';

interface Interna {
  alternar(c: string, marcada: boolean): void;
  elegidas(): string[];
  bloqueada(c: string): boolean;
  apaisado(): boolean;
  etiquetas: { patchValue(v: object): void };
  descargarListado(): Promise<void>;
  descargarEtiquetas(): Promise<void>;
  errorListado(): string | null;
  errorEtiquetas(): string | null;
  etiquetasQueSalen(): number | null;
}

describe('ListadosCensoPagina', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
        { provide: SesionService, useValue: { recargar: () => Promise.resolve() } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.match('/api/censo/categorias').forEach((r) => r.flush([]));
    backend.verify();
    vi.restoreAllMocks();
  });

  async function abrir(
    url: string,
    normal: RecuentoCenso,
    familia: RecuentoCenso = normal,
  ): Promise<ComponentFixture<ListadosCensoPagina>> {
    await TestBed.inject(Router).navigateByUrl(url);
    const fixture = TestBed.createComponent(ListadosCensoPagina);
    fixture.detectChanges();
    const peticiones = backend.match((r) => r.url === RECUENTO);
    expect(peticiones).toHaveLength(2);
    peticiones.find((p) => !p.request.params.has('porFamilia'))!.flush(normal);
    peticiones.find((p) => p.request.params.has('porFamilia'))!.flush(familia);
    await new Promise((r) => setTimeout(r));
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('cuenta con los filtros de la URL y los resume', async () => {
    const f = await abrir(
      '/?edadDesde=65&acceso=SIN_ACCESO',
      { total: 12, sinDireccion: 2, etiquetas: 10, maximo: 5000 },
      { total: 12, sinDireccion: 2, etiquetas: 7, maximo: 5000 },
    );
    const texto = f.nativeElement.textContent as string;
    expect(texto).toContain('censo.listados.salen');
    expect(texto).toContain('censo.avanzado.rango.desde');
    expect(texto).toContain('censo.avanzado.acceso_SIN_ACCESO');
    expect(texto).toContain('censo.listados.sin_direccion');
    const interna = f.componentInstance as unknown as Interna;
    expect(interna.etiquetasQueSalen()).toBe(10);
    interna.etiquetas.patchValue({ porFamilia: true });
    expect(interna.etiquetasQueSalen()).toBe(7);
    // «Volver» lleva al censo con los mismos filtros.
    const volver = f.nativeElement.querySelector('a') as HTMLAnchorElement;
    expect(volver.getAttribute('href')).toContain('edadDesde=65');
  });

  it('elige hasta 8 columnas en el orden de la lista y avisa del apaisado', async () => {
    const f = await abrir('/', { total: 3, sinDireccion: 0, etiquetas: 3, maximo: 5000 });
    const interna = f.componentInstance as unknown as Interna;
    expect(interna.elegidas()).toEqual(['NUMERO', 'NOMBRE', 'FECHA_ALTA', 'ANTIGUEDAD']);
    expect(interna.apaisado()).toBe(false);
    interna.alternar('DIRECCION', true);
    interna.alternar('DNI', true);
    expect(interna.elegidas()).toEqual([
      'NUMERO',
      'NOMBRE',
      'DNI',
      'FECHA_ALTA',
      'ANTIGUEDAD',
      'DIRECCION',
    ]);
    expect(interna.apaisado()).toBe(true);
    interna.alternar('EMAIL', true);
    interna.alternar('PAGADOR', true);
    expect(interna.bloqueada('ACCESO')).toBe(true);
    expect(interna.bloqueada('NUMERO')).toBe(false);

    for (const c of [...interna.elegidas()]) interna.alternar(c, false);
    await interna.descargarListado();
    expect(interna.errorListado()).toBe('censo.listados.error_columnas');
    backend.expectNone('/api/censo/listado');
  });

  it('descarga el listado y muestra el error si falla', async () => {
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const f = await abrir('/?estado=BAJA', {
      total: 3,
      sinDireccion: 0,
      etiquetas: 3,
      maximo: 5000,
    });
    const interna = f.componentInstance as unknown as Interna;
    const espera = interna.descargarListado();
    const peticion = backend.expectOne((r) => r.url === '/api/censo/listado');
    expect(peticion.request.params.get('estado')).toBe('BAJA');
    expect(peticion.request.params.get('columnas')).toBe('NUMERO,NOMBRE,FECHA_ALTA,ANTIGUEDAD');
    peticion.flush(new Blob(['%PDF']));
    await espera;
    expect(interna.errorListado()).toBeNull();

    const otra = interna.descargarListado();
    backend
      .expectOne((r) => r.url === '/api/censo/listado')
      .flush(
        new Blob([JSON.stringify({ error: 'demasiadas_peticiones' })], {
          type: 'application/json',
        }),
        {
          status: 429,
          statusText: 'Too Many',
        },
      );
    await otra;
    expect(interna.errorListado()).toBe('errores.demasiadas_peticiones');
  });

  it('valida la posición de la primera etiqueta antes de descargar', async () => {
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const f = await abrir('/', { total: 3, sinDireccion: 1, etiquetas: 2, maximo: 5000 });
    const interna = f.componentInstance as unknown as Interna;
    interna.etiquetas.patchValue({ inicio: 25 });
    await interna.descargarEtiquetas();
    expect(interna.errorEtiquetas()).toBe('censo.listados.error_inicio');
    backend.expectNone('/api/censo/etiquetas');

    interna.etiquetas.patchValue({ inicio: 7, porFamilia: true });
    const espera = interna.descargarEtiquetas();
    const peticion = backend.expectOne((r) => r.url === '/api/censo/etiquetas');
    expect(peticion.request.params.get('inicio')).toBe('7');
    expect(peticion.request.params.get('porFamilia')).toBe('true');
    peticion.flush(new Blob(['%PDF']));
    await espera;
  });

  it('si salen demasiados no ofrece descargar', async () => {
    const f = await abrir('/', { total: 6000, sinDireccion: null, etiquetas: null, maximo: 5000 });
    const texto = f.nativeElement.textContent as string;
    expect(texto).toContain('censo.listados.demasiados');
    expect(texto).not.toContain('censo.listados.descargar_pdf');
  });

  it('sin hermanos lo dice', async () => {
    const f = await abrir('/', { total: 0, sinDireccion: 0, etiquetas: 0, maximo: 5000 });
    expect(f.nativeElement.textContent).toContain('censo.listados.vacio');
  });
});
