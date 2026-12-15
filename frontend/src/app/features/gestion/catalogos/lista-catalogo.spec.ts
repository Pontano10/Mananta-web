import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { ListaCatalogo } from './lista-catalogo';

const API = '/api/entidad/actos';
const ACTOS = [
  { id: 'a1', nombre: 'Junta ordinaria' },
  { id: 'a2', nombre: 'Junta extraordinaria' },
  { id: 'a3', nombre: 'Culto' },
];

interface Interna {
  nuevo: { setValue: (v: string) => void };
  nombreEditado: { setValue: (v: string) => void };
  anadir: () => Promise<void>;
  empezarEdicion: (e: { id: string; nombre: string }) => void;
  guardarNombre: (e: { id: string; nombre: string }) => Promise<void>;
  pedirBorrado: (e: { id: string; nombre: string }) => void;
  confirmarBorrado: (e: { id: string; nombre: string }) => Promise<void>;
  mover: (i: number, d: -1 | 1) => Promise<void>;
  error: () => string | null;
}

describe('ListaCatalogo', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      catalogos: { confirmar_borrar: '¿Borrar «{{nombre}}»?' },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function abrir(puedeEditar = true): Promise<ComponentFixture<ListaCatalogo>> {
    const fixture = TestBed.createComponent(ListaCatalogo);
    fixture.componentRef.setInput('catalogo', 'actos');
    fixture.componentRef.setInput('puedeEditar', puedeEditar);
    fixture.detectChanges();
    backend.expectOne(API).flush(ACTOS);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  const interna = (f: ComponentFixture<ListaCatalogo>) => f.componentInstance as unknown as Interna;
  const nombres = (f: ComponentFixture<ListaCatalogo>) =>
    Array.from(f.nativeElement.querySelectorAll('.nombre') as NodeListOf<HTMLElement>).map((n) =>
      n.textContent?.trim(),
    );

  it('muestra los elementos en orden', async () => {
    const fixture = await abrir();
    expect(nombres(fixture)).toEqual(['Junta ordinaria', 'Junta extraordinaria', 'Culto']);
  });

  it('añade al final y limpia el campo', async () => {
    const fixture = await abrir();
    interna(fixture).nuevo.setValue('  Convivencia ');
    const hecho = interna(fixture).anadir();
    const peticion = backend.expectOne(API);
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.body).toEqual({ nombre: 'Convivencia' });
    peticion.flush({ id: 'a4', nombre: 'Convivencia' });
    await hecho;
    fixture.detectChanges();
    expect(nombres(fixture).at(-1)).toBe('Convivencia');
  });

  it('un nombre repetido muestra el error del servidor', async () => {
    const fixture = await abrir();
    interna(fixture).nuevo.setValue('culto');
    const hecho = interna(fixture).anadir();
    backend
      .expectOne(API)
      .flush({ error: 'nombre_repetido' }, { status: 409, statusText: 'Conflict' });
    await hecho;
    expect(interna(fixture).error()).toBe('errores.nombre_repetido');
  });

  it('cambia el nombre de uno', async () => {
    const fixture = await abrir();
    interna(fixture).empezarEdicion(ACTOS[2]);
    interna(fixture).nombreEditado.setValue('Culto anual');
    const hecho = interna(fixture).guardarNombre(ACTOS[2]);
    const peticion = backend.expectOne(`${API}/a3`);
    expect(peticion.request.method).toBe('PUT');
    peticion.flush({ id: 'a3', nombre: 'Culto anual' });
    await hecho;
    fixture.detectChanges();
    expect(nombres(fixture)).toContain('Culto anual');
  });

  it('borrar pide confirmación antes de llamar a la API', async () => {
    const fixture = await abrir();
    interna(fixture).pedirBorrado(ACTOS[0]);
    fixture.detectChanges();
    backend.expectNone(`${API}/a1`);
    expect(fixture.nativeElement.querySelector('[role="alertdialog"]').textContent).toContain(
      '¿Borrar «Junta ordinaria»?',
    );

    const hecho = interna(fixture).confirmarBorrado(ACTOS[0]);
    const peticion = backend.expectOne(`${API}/a1`);
    expect(peticion.request.method).toBe('DELETE');
    peticion.flush(null, { status: 204, statusText: 'No Content' });
    await hecho;
    fixture.detectChanges();
    expect(nombres(fixture)).toEqual(['Junta extraordinaria', 'Culto']);
  });

  it('subir uno envía el orden completo', async () => {
    const fixture = await abrir();
    const hecho = interna(fixture).mover(1, -1);
    const peticion = backend.expectOne(`${API}/orden`);
    expect(peticion.request.body).toEqual({ ids: ['a2', 'a1', 'a3'] });
    peticion.flush([ACTOS[1], ACTOS[0], ACTOS[2]]);
    await hecho;
    fixture.detectChanges();
    expect(nombres(fixture)[0]).toBe('Junta extraordinaria');
  });

  it('sin permiso de edición no hay botones ni se llama a la API', async () => {
    const fixture = await abrir(false);
    expect(fixture.nativeElement.querySelectorAll('button').length).toBe(0);
    interna(fixture).nuevo.setValue('Otro');
    await interna(fixture).anadir();
    backend.expectNone(API);
  });

  describe('categorías de cuota (S17)', () => {
    const CATEGORIAS = '/api/censo/categorias';
    const LISTA = [
      { id: 'c1', nombre: 'Adulto', activa: true, porDefecto: true, hermanos: 10 },
      { id: 'c2', nombre: 'Menor', activa: true, porDefecto: false, hermanos: 2 },
    ];

    async function abrirCategorias(): Promise<ComponentFixture<ListaCatalogo>> {
      const fixture = TestBed.createComponent(ListaCatalogo);
      fixture.componentRef.setInput('catalogo', 'categorias');
      fixture.componentRef.setInput('puedeEditar', true);
      fixture.detectChanges();
      backend.expectOne(CATEGORIAS).flush(LISTA);
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture;
    }

    const boton = (f: ComponentFixture<ListaCatalogo>, texto: string) =>
      Array.from(
        f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>,
      ).filter((b) => b.textContent?.includes(texto));

    it('la de por defecto no se desactiva; las demás se desactivan y se marcan por defecto', async () => {
      const f = await abrirCategorias();
      expect(f.nativeElement.textContent).toContain('catalogos.categorias.por_defecto');
      // Solo «Menor» ofrece desactivar y marcar por defecto.
      expect(boton(f, 'catalogos.categorias.desactivar')).toHaveLength(1);
      expect(boton(f, 'catalogos.categorias.marcar_por_defecto')).toHaveLength(1);

      boton(f, 'catalogos.categorias.desactivar')[0].click();
      const desactivar = backend.expectOne(`${CATEGORIAS}/c2/activa`);
      expect(desactivar.request.body).toEqual({ activa: false });
      desactivar.flush({ ...LISTA[1], activa: false });
      await f.whenStable();
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('catalogos.categorias.desactivada');
      expect(boton(f, 'catalogos.categorias.marcar_por_defecto')).toHaveLength(0);
    });

    it('marcar por defecto recarga la lista entera', async () => {
      const f = await abrirCategorias();
      boton(f, 'catalogos.categorias.marcar_por_defecto')[0].click();
      backend.expectOne(`${CATEGORIAS}/c2/por-defecto`).flush([
        { ...LISTA[0], porDefecto: false },
        { ...LISTA[1], porDefecto: true },
      ]);
      await f.whenStable();
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('catalogos.por_defecto_marcada');
      expect(boton(f, 'catalogos.categorias.desactivar')).toHaveLength(1);
    });

    it('una categoría con hermanos no se borra y lo explica', async () => {
      const f = await abrirCategorias();
      const interna = f.componentInstance as unknown as Interna;
      interna.pedirBorrado(LISTA[1]);
      const hecho = interna.confirmarBorrado(LISTA[1]);
      backend
        .expectOne(`${CATEGORIAS}/c2`)
        .flush({ error: 'en_uso' }, { status: 409, statusText: 'Conflict' });
      await hecho;
      expect(interna.error()).toBe('catalogos.categorias.en_uso');
    });
  });
});
