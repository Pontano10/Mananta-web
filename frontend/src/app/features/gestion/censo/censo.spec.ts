import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { CensoPagina } from './censo';
import { HermanoListado, PaginaHermanos, nombreCompleto } from './censo.service';

const HERMANOS = '/api/censo/hermanos';

// Datos inventados.
const ANA: HermanoListado = {
  id: 'h-ana',
  numero: 1,
  nombre: 'Ana',
  apellido1: 'Pérez',
  apellido2: 'Ruiz',
  estado: 'ACTIVO',
  email: 'ana@ejemplo.test',
  acceso: 'CON_ACCESO',
  fechaBaja: null,
  antiguedad: { desde: '2000-01-01', anios: 26, meses: 11 },
};

const LUIS: HermanoListado = {
  id: 'h-luis',
  numero: 2,
  nombre: 'Luis',
  apellido1: 'García',
  apellido2: null,
  estado: 'ACTIVO',
  email: null,
  acceso: 'SIN_ACCESO',
  fechaBaja: null,
  antiguedad: { desde: '2020-01-01', anios: 6, meses: 11 },
};

const PEPE: HermanoListado = {
  ...LUIS,
  id: 'h-pepe',
  numero: 3,
  nombre: 'Pepe',
  estado: 'BAJA',
  fechaBaja: '2024-03-01',
};

function pagina(elementos: HermanoListado[], total = elementos.length): PaginaHermanos {
  return { elementos, pagina: 0, tamano: 50, total };
}

describe('CensoPagina', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['CENSO:EDITAR'];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) || permisos.includes(p.replace(':VER', ':EDITAR')),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // El filtro por categoría (S17) se carga aparte: las pruebas que no lo miran lo dejan pendiente.
    backend.match(CATEGORIAS).forEach((r) => r.flush(LISTA_CATEGORIAS));
    backend.verify();
  });

  const CATEGORIAS = '/api/censo/categorias';
  const LISTA_CATEGORIAS = [
    { id: 'c1', nombre: 'Adulto', activa: true, porDefecto: true, hermanos: 2 },
    { id: 'c2', nombre: 'Menor', activa: true, porDefecto: false, hermanos: 0 },
  ];

  async function abrir(datos = pagina([ANA, LUIS])): Promise<ComponentFixture<CensoPagina>> {
    const fixture = TestBed.createComponent(CensoPagina);
    fixture.detectChanges();
    backend.expectOne((r) => r.url === HERMANOS).flush(structuredClone(datos));
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('muestra cada hermano con su número, sus apellidos y su acceso, y enlaza a su ficha', async () => {
    const f = await abrir();
    const enlaces = Array.from(
      f.nativeElement.querySelectorAll('a.hermano') as NodeListOf<HTMLAnchorElement>,
    );
    expect(enlaces).toHaveLength(2);
    expect(enlaces[0].textContent).toContain('Pérez Ruiz, Ana');
    expect(enlaces[0].textContent).toContain('censo.acceso.CON_ACCESO');
    expect(enlaces[0].getAttribute('href')).toBe('/gestion/censo/h-ana');
    expect(enlaces[1].textContent).toContain('García, Luis');
  });

  it('busca desde la primera página con el texto escrito', async () => {
    const f = await abrir();
    const entrada = f.nativeElement.querySelector('input[type="search"]') as HTMLInputElement;
    entrada.value = ' 12345678Z ';
    entrada.dispatchEvent(new Event('input'));
    (f.nativeElement.querySelector('form.busqueda') as HTMLFormElement).dispatchEvent(
      new Event('submit'),
    );
    const peticion = backend.expectOne((r) => r.url === HERMANOS);
    expect(peticion.request.params.get('buscar')).toBe('12345678Z');
    expect(peticion.request.params.get('pagina')).toBe('0');
    peticion.flush(pagina([ANA]));
  });

  it('sin CENSO:EDITAR no ofrece dar de alta ni renumerar', async () => {
    permisos = ['CENSO:VER'];
    const f = await abrir();
    expect(f.nativeElement.textContent).not.toContain('censo.nuevo');
    expect(f.nativeElement.textContent).not.toContain('censo.renumerar.enlace');
  });

  it('por defecto pide solo los activos por número', () => {
    const fixture = TestBed.createComponent(CensoPagina);
    fixture.detectChanges();
    const peticion = backend.expectOne((r) => r.url === HERMANOS);
    expect(peticion.request.params.get('estado')).toBe('ACTIVO');
    expect(peticion.request.params.get('orden')).toBe('NUMERO');
    peticion.flush(pagina([ANA]));
  });

  it('al ordenar por antigüedad vuelve a pedir desde la primera página', async () => {
    const f = await abrir();
    const pagina0 = f.componentInstance as unknown as {
      busqueda: { controls: { orden: { setValue(v: string): void } } };
      buscar(): void;
    };
    pagina0.busqueda.controls.orden.setValue('ANTIGUEDAD');
    pagina0.buscar();
    const peticion = backend.expectOne((r) => r.url === HERMANOS);
    expect(peticion.request.params.get('orden')).toBe('ANTIGUEDAD');
    expect(peticion.request.params.get('pagina')).toBe('0');
    peticion.flush(pagina([ANA]));
  });

  it('muestra la antigüedad de los activos y la fecha de baja de los demás', async () => {
    const f = await abrir(pagina([ANA, PEPE]));
    const enlaces = Array.from(
      f.nativeElement.querySelectorAll('a.hermano') as NodeListOf<HTMLAnchorElement>,
    );
    expect(enlaces[0].textContent).toContain('censo.antiguedad_corta');
    expect(enlaces[1].textContent).toContain('censo.baja_el');
    expect(enlaces[1].textContent).toContain('censo.estado.BAJA');
  });

  it('con el censo vacío lo dice', async () => {
    const f = await abrir(pagina([]));
    expect(f.nativeElement.textContent).toContain('censo.vacio');
  });

  it('el nombre completo pone primero los apellidos', () => {
    expect(nombreCompleto(LUIS)).toBe('García, Luis');
  });

  it('filtra por categoría de cuota y enlaza a la lista de categorías', async () => {
    const f = await abrir();
    const enlace = Array.from(
      f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
    ).find((a) => a.textContent?.includes('censo.categorias_enlace'));
    expect(enlace?.getAttribute('href')).toBe('/gestion/censo/categorias');

    const interna = f.componentInstance as unknown as {
      busqueda: { patchValue: (v: object) => void };
      buscar: () => void;
    };
    interna.busqueda.patchValue({ categoria: 'c2' });
    interna.buscar();
    const peticion = backend.expectOne((r) => r.url === HERMANOS);
    expect(peticion.request.params.get('categoria')).toBe('c2');
    peticion.flush(pagina([]));
  });
});
