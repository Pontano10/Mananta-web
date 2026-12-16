import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormGroup } from '@angular/forms';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { DocumentoEditorPagina } from './documento-editor';
import { DocumentosPagina } from './documentos';
import {
  Carpeta,
  DocumentoDetalle,
  claveTipo,
  hijasDe,
  nombreConRuta,
  rutaDe,
} from './documentos.service';

const API = '/api/documentos';
// Datos inventados.
const CARPETAS: Carpeta[] = [
  { id: 'c-1', nombre: 'Actas', padreId: null, nivel: 1, documentos: 0 },
  { id: 'c-2', nombre: '2026', padreId: 'c-1', nivel: 2, documentos: 1 },
  { id: 'c-3', nombre: 'Estatutos', padreId: null, nivel: 1, documentos: 2 },
];
const DOCUMENTO: DocumentoDetalle = {
  id: 'd-1',
  titulo: 'Reglamento',
  descripcion: null,
  carpetaId: 'c-3',
  ruta: [CARPETAS[2]],
  visibilidad: 'INTERNO',
  perfiles: [],
  hermanos: [],
  versiones: [
    {
      id: 'v-2',
      numero: 2,
      nombre: 'reglamento-2.pdf',
      tipoMime: 'application/pdf',
      tamano: 4096,
      nota: 'Reforma',
      subidoPor: 'Secretaría',
      subido: '2026-12-16T10:00:00Z',
      vigente: true,
    },
    {
      id: 'v-1',
      numero: 1,
      nombre: 'reglamento.pdf',
      tipoMime: 'application/pdf',
      tamano: 2048,
      nota: null,
      subidoPor: 'Secretaría',
      subido: '2026-12-01T10:00:00Z',
      vigente: false,
    },
  ],
  publicadoEn: null,
  creado: '2026-12-01T10:00:00Z',
  actualizado: '2026-12-16T10:00:00Z',
};

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

const boton = (f: ComponentFixture<unknown>, clave: string) =>
  Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
    (b) => b.textContent?.includes(clave),
  );

describe('Documentos (Gestión)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['DOCUMENTOS:EDITAR'];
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

  it('utilidades: ruta, subcarpetas y tipo de fichero', () => {
    expect(rutaDe(CARPETAS, 'c-2').map((c) => c.nombre)).toEqual(['Actas', '2026']);
    expect(rutaDe(CARPETAS, null)).toEqual([]);
    expect(hijasDe(CARPETAS, null).map((c) => c.nombre)).toEqual(['Actas', 'Estatutos']);
    expect(nombreConRuta(CARPETAS, 'c-2')).toBe('Actas / 2026');
    expect(claveTipo('application/pdf')).toBe('documentos.tipos.pdf');
    expect(claveTipo('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')).toBe(
      'documentos.tipos.excel',
    );
    expect(claveTipo('image/png')).toBe('documentos.tipos.imagen');
    expect(claveTipo(null)).toBe('documentos.tipos.otro');
  });

  it('la raíz muestra sus carpetas y documentos y ofrece subir', async () => {
    const f = TestBed.createComponent(DocumentosPagina);
    f.detectChanges();
    backend.expectOne(`${API}/carpetas`).flush(CARPETAS);
    const lista = backend.expectOne((r) => r.url === API);
    expect(lista.request.params.has('carpeta')).toBe(false);
    lista.flush({
      elementos: [
        {
          id: 'd-9',
          titulo: 'Memoria',
          carpetaId: null,
          visibilidad: 'TODOS',
          versionVigente: 1,
          nombre: 'memoria.pdf',
          tipoMime: 'application/pdf',
          tamano: 2048,
          actualizado: '2026-12-15T10:00:00Z',
        },
      ],
      pagina: 0,
      tamano: 50,
      total: 1,
    });
    await esperar(f);
    const enlaces = Array.from(
      f.nativeElement.querySelectorAll('.lista a') as NodeListOf<HTMLAnchorElement>,
    ).map((a) => a.getAttribute('href'));
    expect(enlaces).toEqual([
      '/gestion/documentos?carpeta=c-1',
      '/gestion/documentos?carpeta=c-3',
      '/gestion/documentos/d-9',
    ]);
    expect(f.nativeElement.textContent).toContain('documentos.visibilidad.TODOS');
    expect(f.nativeElement.querySelector('a[href="/gestion/documentos/nuevo"]')).not.toBeNull();
    // En la raíz no hay carpeta que renombrar ni borrar.
    expect(boton(f, 'documentos.borrar_carpeta')).toBeUndefined();
  });

  it('crear una carpeta la pone dentro de la actual y explica los errores', async () => {
    const f = TestBed.createComponent(DocumentosPagina);
    f.detectChanges();
    backend.expectOne(`${API}/carpetas`).flush(CARPETAS);
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    boton(f, 'documentos.nueva_carpeta')!.click();
    f.detectChanges();
    const campo = f.nativeElement.querySelector('.panel input') as HTMLInputElement;
    campo.value = 'Actas';
    campo.dispatchEvent(new Event('input'));
    boton(f, 'documentos.crear_carpeta')!.click();
    const peticion = backend.expectOne({ method: 'POST', url: `${API}/carpetas` });
    expect(peticion.request.body).toEqual({ nombre: 'Actas', padreId: null });
    peticion.flush({ error: 'nombre_repetido' }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('errores.nombre_repetido');
  });

  it('con solo VER no se ofrece subir ni tocar carpetas', async () => {
    permisos = ['DOCUMENTOS:VER'];
    const f = TestBed.createComponent(DocumentosPagina);
    f.detectChanges();
    backend.expectOne(`${API}/carpetas`).flush([]);
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('documentos.vacio');
    expect(f.nativeElement.querySelector('a[href="/gestion/documentos/nuevo"]')).toBeNull();
    expect(boton(f, 'documentos.nueva_carpeta')).toBeUndefined();
  });

  describe('Editor', () => {
    async function abrir(
      documento: DocumentoDetalle | null = DOCUMENTO,
    ): Promise<ComponentFixture<DocumentoEditorPagina>> {
      const f = TestBed.createComponent(DocumentoEditorPagina);
      if (documento) f.componentRef.setInput('id', documento.id);
      else f.componentRef.setInput('carpeta', 'c-2');
      f.detectChanges();
      if (documento) backend.expectOne(`${API}/${documento.id}`).flush(structuredClone(documento));
      backend.expectOne(`${API}/carpetas`).flush(CARPETAS);
      backend.expectOne(`${API}/destinatarios/perfiles`).flush([]);
      await esperar(f);
      return f;
    }

    const formulario = (f: ComponentFixture<DocumentoEditorPagina>) =>
      (f.componentInstance as unknown as { formulario: FormGroup }).formulario;

    it('subir uno nuevo exige fichero, manda datos y fichero juntos y lleva a su página', async () => {
      const f = await abrir(null);
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      expect(formulario(f).getRawValue().carpetaId).toBe('c-2');
      formulario(f).patchValue({ titulo: '  Acta de cabildo ', nota: 'Primera' });
      boton(f, 'documentos.subir_boton')!.click();
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('documentos.error.fichero');

      const campo = f.nativeElement.querySelector('#fichero') as HTMLInputElement;
      Object.defineProperty(campo, 'files', {
        value: [new File(['%PDF'], 'acta.pdf', { type: 'application/pdf' })],
      });
      campo.dispatchEvent(new Event('change'));
      boton(f, 'documentos.subir_boton')!.click();
      const peticion = backend.expectOne((r) => r.method === 'POST' && r.url === API);
      expect(peticion.request.params.get('nota')).toBe('Primera');
      const cuerpo = peticion.request.body as FormData;
      expect((cuerpo.get('fichero') as File).name).toBe('acta.pdf');
      const datos = JSON.parse(await (cuerpo.get('datos') as Blob).text());
      expect(datos).toEqual({
        titulo: 'Acta de cabildo',
        descripcion: null,
        carpetaId: 'c-2',
        visibilidad: 'INTERNO',
        perfiles: [],
        hermanos: [],
      });
      peticion.flush(structuredClone(DOCUMENTO));
      await esperar(f);
      expect(navegar).toHaveBeenCalledWith(['/gestion/documentos', 'd-1'], {
        replaceUrl: true,
        state: { aviso: 'documentos.subido' },
      });
    });

    it('publicar en el portal pide confirmación con cuántas personas lo verán', async () => {
      const f = await abrir();
      formulario(f).patchValue({ visibilidad: 'TODOS' });
      f.detectChanges();
      boton(f, 'documentos.guardar')!.click();
      const alcance = backend.expectOne({ method: 'POST', url: `${API}/alcance` });
      expect(alcance.request.body).toEqual({ visibilidad: 'TODOS', perfiles: [], hermanos: [] });
      alcance.flush({ personas: 42 });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('documentos.confirmar_publicar');
      boton(f, 'documentos.si_publicar')!.click();
      const peticion = backend.expectOne({ method: 'PUT', url: `${API}/d-1` });
      expect(peticion.request.body.visibilidad).toBe('TODOS');
      peticion.flush({
        ...structuredClone(DOCUMENTO),
        visibilidad: 'TODOS',
        publicadoEn: '2026-12-16T11:00:00Z',
      });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('documentos.publicado');
    });

    it('las versiones se descargan y solo las antiguas se pueden borrar, con confirmación', async () => {
      const f = await abrir();
      const borrables = Array.from(
        f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>,
      ).filter((b) => b.textContent?.includes('documentos.borrar_version_n'));
      expect(borrables.length).toBe(1);
      borrables[0].click();
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('documentos.confirmar_borrar_version');
      boton(f, 'documentos.si_borrar')!.click();
      backend
        .expectOne({ method: 'DELETE', url: `${API}/d-1/versiones/v-1` })
        .flush({ ...structuredClone(DOCUMENTO), versiones: [DOCUMENTO.versiones[0]] });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('documentos.version_borrada');

      boton(f, 'documentos.descargar_version')!.click();
      backend.expectOne(`${API}/d-1/versiones/v-2/descarga`).flush(
        new Blob([JSON.stringify({ error: 'demasiadas_peticiones' })], {
          type: 'application/problem+json',
        }),
        {
          status: 429,
          statusText: 'Too Many',
        },
      );
      await esperar(f);
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('errores.demasiadas_peticiones');
    });

    it('subir una versión nueva manda el fichero y la nota', async () => {
      const f = await abrir();
      const campo = f.nativeElement.querySelector('#fichero-version') as HTMLInputElement;
      Object.defineProperty(campo, 'files', {
        value: [new File(['%PDF'], 'v3.pdf', { type: 'application/pdf' })],
      });
      campo.dispatchEvent(new Event('change'));
      f.detectChanges();
      boton(f, 'documentos.subir_version')!.click();
      const peticion = backend.expectOne({ method: 'POST', url: `${API}/d-1/versiones` });
      expect((peticion.request.body as FormData).get('fichero')).toBeInstanceOf(File);
      peticion.flush({ error: 'max_versiones' }, { status: 409, statusText: 'Conflict' });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('errores.max_versiones');
    });

    it('borrar el documento pide confirmación y vuelve a su carpeta', async () => {
      const f = await abrir();
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      boton(f, 'documentos.borrar_documento')!.click();
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('documentos.confirmar_borrar');
      boton(f, 'documentos.si_borrar')!.click();
      backend.expectOne({ method: 'DELETE', url: `${API}/d-1` }).flush(null);
      await esperar(f);
      expect(navegar).toHaveBeenCalledWith(['/gestion/documentos'], {
        queryParams: { carpeta: 'c-3' },
      });
    });

    it('con solo VER queda en lectura y sin acciones', async () => {
      permisos = ['DOCUMENTOS:VER'];
      const f = TestBed.createComponent(DocumentoEditorPagina);
      f.componentRef.setInput('id', 'd-1');
      f.detectChanges();
      backend.expectOne(`${API}/d-1`).flush(structuredClone(DOCUMENTO));
      backend.expectOne(`${API}/carpetas`).flush(CARPETAS);
      await esperar(f);
      expect(
        (f.nativeElement.querySelector('input[formControlName="titulo"]') as HTMLInputElement)
          .disabled,
      ).toBe(true);
      expect(boton(f, 'documentos.guardar')).toBeUndefined();
      expect(boton(f, 'documentos.borrar_version_n')).toBeUndefined();
      expect(f.nativeElement.querySelector('#fichero-version')).toBeNull();
      expect(boton(f, 'documentos.descargar_version')).toBeDefined();
    });
  });
});
