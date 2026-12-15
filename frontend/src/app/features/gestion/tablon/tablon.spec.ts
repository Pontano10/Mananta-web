import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, FormGroup } from '@angular/forms';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { AnuncioEditorPagina } from './anuncio-editor';
import { AnunciosPagina } from './anuncios';
import { AnuncioDetalle, claveEstado, nombreHermano, tamanoLegible } from './tablon.service';

const API = '/api/tablon';
// Datos inventados.
const HERMANO = { id: 'h-1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null };
const PERFILES = [
  { id: 'p-1', codigo: 'SECRETARIA', nombre: 'Secretaría', tipo: 'BASE' },
  { id: 'p-2', codigo: 'JUNTA', nombre: 'Junta de gobierno', tipo: 'CARGO' },
];
const ANUNCIO: AnuncioDetalle = {
  id: 'a-1',
  titulo: 'Cabildo de cuentas',
  cuerpoHtml: '<p>Texto</p>',
  estado: 'BORRADOR',
  caducado: false,
  destino: 'SELECCION',
  caducaEl: null,
  perfiles: [PERFILES[1] as AnuncioDetalle['perfiles'][number]],
  hermanos: [HERMANO],
  adjuntos: [{ id: 'f-1', nombre: 'orden.pdf', tipoMime: 'application/pdf', tamano: 2048 }],
  publicadoEn: null,
  avisoEnviadoEn: null,
  creado: '2026-12-15T10:00:00Z',
  actualizado: '2026-12-15T10:00:00Z',
};

/** Lo que las pruebas tocan del editor sin pasar por la plantilla. */
interface EditorInterno {
  formulario: FormGroup;
  buscar: FormControl<string>;
  cambiarPerfil: (id: string, elegido: boolean) => void;
  buscarHermanos: () => Promise<void>;
}

function interno(f: ComponentFixture<AnuncioEditorPagina>): EditorInterno {
  return f.componentInstance as unknown as EditorInterno;
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

const boton = (f: ComponentFixture<unknown>, clave: string) =>
  Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
    (b) => b.textContent?.includes(clave),
  );

describe('Tablón (Gestión)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['TABLON:EDITAR'];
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
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
            recargar: () => Promise.resolve(),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('utilidades: estado mostrado, tamaño y nombre', () => {
    expect(claveEstado({ estado: 'PUBLICADO', caducado: true })).toBe('tablon.estados.CADUCADO');
    expect(claveEstado({ estado: 'RETIRADO', caducado: false })).toBe('tablon.estados.RETIRADO');
    expect(tamanoLegible(2048)).toBe('2 KB');
    expect(tamanoLegible(2.5 * 1024 * 1024)).toBe('2,5 MB');
    expect(nombreHermano(HERMANO)).toBe('Ana Pérez');
  });

  it('la lista empieza por los vigentes y enlaza a cada anuncio', async () => {
    const f = TestBed.createComponent(AnunciosPagina);
    f.detectChanges();
    const peticion = backend.expectOne((r) => r.url === `${API}/anuncios`);
    expect(peticion.request.params.get('estado')).toBe('VIGENTES');
    peticion.flush({
      elementos: [
        {
          id: 'a-1',
          titulo: 'Cabildo',
          estado: 'PUBLICADO',
          caducado: false,
          destino: 'TODOS',
          caducaEl: '2026-12-31',
          publicadoEn: '2026-12-15T10:00:00Z',
          avisoEnviado: true,
          adjuntos: 2,
          actualizado: '2026-12-15T10:00:00Z',
        },
      ],
      pagina: 0,
      tamano: 50,
      total: 1,
    });
    await esperar(f);
    const enlace = f.nativeElement.querySelector('.lista a') as HTMLAnchorElement;
    expect(enlace.getAttribute('href')).toBe('/gestion/tablon/a-1');
    expect(enlace.textContent).toContain('Cabildo');
    expect(enlace.textContent).toContain('tablon.con_aviso');
    expect(f.nativeElement.querySelector('a[href="/gestion/tablon/nuevo"]')).not.toBeNull();
  });

  it('con solo VER no se ofrece crear', async () => {
    permisos = ['TABLON:VER'];
    const f = TestBed.createComponent(AnunciosPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/anuncios`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('tablon.vacio');
    expect(f.nativeElement.querySelector('a[href="/gestion/tablon/nuevo"]')).toBeNull();
  });

  describe('Editor', () => {
    async function abrir(
      anuncio: AnuncioDetalle | null = ANUNCIO,
    ): Promise<ComponentFixture<AnuncioEditorPagina>> {
      const f = TestBed.createComponent(AnuncioEditorPagina);
      if (anuncio) f.componentRef.setInput('id', anuncio.id);
      f.detectChanges();
      if (anuncio)
        backend.expectOne(`${API}/anuncios/${anuncio.id}`).flush(structuredClone(anuncio));
      backend.expectOne(`${API}/destinatarios/perfiles`).flush(PERFILES);
      await esperar(f);
      return f;
    }

    it('un anuncio nuevo se guarda como borrador con la selección y lleva a su página', async () => {
      const f = await abrir(null);
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const c = interno(f);
      c.formulario.patchValue({
        titulo: '  Cabildo  ',
        cuerpoHtml: '<p>Hola</p>',
        destino: 'SELECCION',
        caducaEl: '2026-12-31',
      });
      f.detectChanges();
      // Perfil marcado y hermano buscado y añadido.
      c.cambiarPerfil('p-2', true);
      c.buscar.setValue('Ana');
      void c.buscarHermanos();
      const busqueda = backend.expectOne((r) => r.url === `${API}/destinatarios/hermanos`);
      expect(busqueda.request.params.get('buscar')).toBe('Ana');
      busqueda.flush([HERMANO]);
      await esperar(f);
      boton(f, 'tablon.anadir')!.click();
      f.detectChanges();
      expect(f.nativeElement.querySelector('.elegidos')?.textContent).toContain('Ana Pérez');

      boton(f, 'tablon.guardar_borrador')!.click();
      const peticion = backend.expectOne({ method: 'POST', url: `${API}/anuncios` });
      expect(peticion.request.body).toEqual({
        titulo: 'Cabildo',
        cuerpoHtml: '<p>Hola</p>',
        destino: 'SELECCION',
        caducaEl: '2026-12-31',
        perfiles: ['p-2'],
        hermanos: ['h-1'],
      });
      peticion.flush(structuredClone(ANUNCIO));
      await esperar(f);
      expect(navegar).toHaveBeenCalledWith(['/gestion/tablon', 'a-1'], { replaceUrl: true });
    });

    it('con destino «todos» no manda selección y muestra los errores del servidor', async () => {
      const f = await abrir();
      interno(f).formulario.patchValue({ destino: 'TODOS', caducaEl: '2020-01-01' });
      f.detectChanges();
      boton(f, 'tablon.guardar')!.click();
      const peticion = backend.expectOne({ method: 'PUT', url: `${API}/anuncios/a-1` });
      expect(peticion.request.body.perfiles).toEqual([]);
      expect(peticion.request.body.hermanos).toEqual([]);
      peticion.flush(
        {
          error: 'validacion',
          campos: [
            { campo: 'caducaEl', mensaje: 'La fecha de caducidad no puede ser anterior a hoy.' },
          ],
        },
        { status: 422, statusText: 'Unprocessable' },
      );
      await esperar(f);
      expect(f.nativeElement.textContent).toContain(
        'La fecha de caducidad no puede ser anterior a hoy.',
      );
    });

    it('publicar enseña a cuántos llega y solo avisa si se marca', async () => {
      const f = await abrir();
      boton(f, 'tablon.publicar')!.click();
      backend.expectOne(`${API}/anuncios/a-1/alcance`).flush({ personas: 12, correos: 9 });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('tablon.confirmar_publicar');
      const casilla = f.nativeElement.querySelector(
        '.confirmacion input[type="checkbox"]',
      ) as HTMLInputElement;
      casilla.click();
      f.detectChanges();
      boton(f, 'tablon.si_publicar')!.click();
      const peticion = backend.expectOne({ method: 'POST', url: `${API}/anuncios/a-1/publicar` });
      expect(peticion.request.body).toEqual({ avisar: true });
      peticion.flush({
        ...structuredClone(ANUNCIO),
        estado: 'PUBLICADO',
        publicadoEn: '2026-12-15T11:00:00Z',
        avisoEnviadoEn: '2026-12-15T11:00:00Z',
      });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('tablon.publicado');
      expect(boton(f, 'tablon.retirar')).toBeDefined();
      expect(boton(f, 'tablon.borrar')).toBeUndefined();
    });

    it('borrar un borrador pide confirmación y vuelve a la lista', async () => {
      const f = await abrir();
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      boton(f, 'tablon.borrar')!.click();
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('tablon.confirmar_borrar');
      boton(f, 'tablon.si_borrar')!.click();
      backend.expectOne({ method: 'DELETE', url: `${API}/anuncios/a-1` }).flush(null);
      await esperar(f);
      expect(navegar).toHaveBeenCalledWith(['/gestion/tablon']);
    });

    it('con el máximo de adjuntos lo explica', async () => {
      const f = await abrir();
      const campo = f.nativeElement.querySelector('#adjunto') as HTMLInputElement;
      const fichero = new File(['%PDF'], 'b.pdf', { type: 'application/pdf' });
      Object.defineProperty(campo, 'files', { value: [fichero] });
      campo.dispatchEvent(new Event('change'));
      const peticion = backend.expectOne({ method: 'POST', url: `${API}/anuncios/a-1/adjuntos` });
      expect(peticion.request.body instanceof FormData).toBe(true);
      peticion.flush({ error: 'max_adjuntos' }, { status: 409, statusText: 'Conflict' });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('errores.max_adjuntos');
    });

    it('con solo VER el formulario queda en lectura y no hay acciones', async () => {
      permisos = ['TABLON:VER'];
      const f = TestBed.createComponent(AnuncioEditorPagina);
      f.componentRef.setInput('id', 'a-1');
      f.detectChanges();
      backend.expectOne(`${API}/anuncios/a-1`).flush(structuredClone(ANUNCIO));
      await esperar(f);
      expect(
        (f.nativeElement.querySelector('input[formControlName="titulo"]') as HTMLInputElement)
          .disabled,
      ).toBe(true);
      expect(boton(f, 'tablon.publicar')).toBeUndefined();
      expect(boton(f, 'tablon.guardar')).toBeUndefined();
      expect(f.nativeElement.querySelector('#adjunto')).toBeNull();
    });
  });
});
