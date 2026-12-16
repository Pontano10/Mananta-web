import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormGroup } from '@angular/forms';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { ActaPagina } from './acta';
import { ActasPagina } from './actas';
import { ActaDetalle, hoyEnMadrid, numeroActa } from './actas.service';

const API = '/api/secretaria';
// Datos inventados.
function acta(cambios: Partial<ActaDetalle> = {}): ActaDetalle {
  return {
    id: 'a-1',
    convocatoriaId: 'c-1',
    titulo: 'Acta de Junta ordinaria',
    cuerpo: '<h3>1. Lectura del acta</h3>',
    incluirAsistentes: true,
    estado: 'BORRADOR',
    anio: 2030,
    numero: null,
    fechaAprobacion: null,
    aprobadaEn: null,
    aprobadaMomento: null,
    pdfHuella: null,
    reunion: {
      entidad: 'Corporación de prueba',
      cif: null,
      tipoEntidad: 'CORPORACION',
      tipoActo: 'Junta ordinaria',
      convocatoria: 'Junta ordinaria',
      fecha: '2030-03-10',
      horaPrimera: '20:00:00',
      horaSegunda: null,
      lugar: 'Sede',
      puntos: ['Lectura del acta'],
      convocados: 3,
      presentes: 2,
      excusados: 1,
      quorum: 'PRIMERA',
      asistentes: ['Ana Pérez', 'Blas Gil'],
      excusadosNombres: ['Celia Ruiz'],
    },
    diligencias: [],
    version: 3,
    creado: '2030-03-10T21:00:00Z',
    actualizado: '2030-03-10T21:00:00Z',
    ...cambios,
  };
}

interface ActaInterna {
  formulario: FormGroup;
  aprobacion: FormGroup;
  diligencia: FormGroup;
  guardar(): Promise<boolean>;
  pedirAprobar(): Promise<void>;
  aprobar(): Promise<void>;
  borrar(): Promise<void>;
  anadirDiligencia(): Promise<void>;
  confirmar(): string | null;
  editable(): boolean;
  hayCambios(): boolean;
  puedeSalir(): boolean;
  aviso(): string | null;
  error(): string | null;
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function textos(f: ComponentFixture<unknown>, selector: string): string[] {
  return Array.from((f.nativeElement as HTMLElement).querySelectorAll(selector)).map(
    (e) => e.textContent?.trim() ?? '',
  );
}

describe('Actas (Secretaría)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['SECRETARIA:EDITAR'];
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
            entidadActiva: signal({ tipo: 'CORPORACION', nombreSede: null }),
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

  it('numera y da la fecha de hoy en Madrid', () => {
    expect(numeroActa({ numero: 3, anio: 2030 })).toBe('3/2030');
    expect(numeroActa({ numero: null, anio: 2030 })).toBe('');
    expect(hoyEnMadrid()).toMatch(/^\d{4}-\d{2}-\d{2}$/);
  });

  describe('Libro', () => {
    async function abrir(pendientes: unknown[]): Promise<ComponentFixture<ActasPagina>> {
      const f = TestBed.createComponent(ActasPagina);
      f.detectChanges();
      const lista = backend.expectOne((r) => r.url === `${API}/actas`);
      expect(lista.request.params.get('anio')).toBe(String(new Date().getFullYear()));
      lista.flush({
        elementos: [
          {
            id: 'a-1',
            convocatoriaId: 'c-0',
            titulo: 'Acta de enero',
            tipoActo: 'Junta ordinaria',
            fechaReunion: '2030-01-12',
            estado: 'APROBADA',
            anio: 2030,
            numero: 1,
            fechaAprobacion: '2030-02-01',
          },
        ],
        pagina: 0,
        tamano: 50,
        total: 1,
      });
      backend.expectOne(`${API}/actas/pendientes`).flush(pendientes);
      await esperar(f);
      return f;
    }

    it('lista las actas con su número y las reuniones pendientes; redactar abre el editor', async () => {
      const f = await abrir([
        { convocatoriaId: 'c-1', titulo: 'Junta de marzo', tipoActo: null, fecha: '2030-03-10' },
      ]);
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(enlaces).toContain('/gestion/secretaria/actas/a-1');
      expect(textos(f, '.nombre').join(' ')).toContain('Junta de marzo');

      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const pagina = f.componentInstance as unknown as {
        redactar(p: unknown): Promise<void>;
        cambiarEstado(e: string): void;
      };
      const hecho = pagina.redactar({ convocatoriaId: 'c-1' });
      const crear = backend.expectOne(`${API}/convocatorias/c-1/acta`);
      expect(crear.request.method).toBe('POST');
      crear.flush(acta());
      await hecho;
      expect(navegar).toHaveBeenCalledWith(['/gestion/secretaria/actas', 'a-1']);

      pagina.cambiarEstado('BORRADOR');
      const filtrada = backend.expectOne((r) => r.url === `${API}/actas`);
      expect(filtrada.request.params.get('estado')).toBe('BORRADOR');
      filtrada.flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
      backend.expectOne(`${API}/actas/pendientes`).flush([]);
      await esperar(f);
    });

    it('con solo VER no ofrece redactar', async () => {
      permisos = ['SECRETARIA:VER'];
      const f = await abrir([
        { convocatoriaId: 'c-1', titulo: 'Junta de marzo', tipoActo: null, fecha: '2030-03-10' },
      ]);
      expect(textos(f, 'button').some((t) => t.includes('secretaria.actas.redactar'))).toBe(false);
    });
  });

  describe('Acta', () => {
    async function abrir(a: ActaDetalle): Promise<ComponentFixture<ActaPagina>> {
      const f = TestBed.createComponent(ActaPagina);
      f.componentRef.setInput('id', a.id);
      f.detectChanges();
      backend.expectOne(`${API}/actas/${a.id}`).flush(structuredClone(a));
      await esperar(f);
      return f;
    }

    it('guarda el borrador con su versión y avisa de los cambios sin guardar', async () => {
      const f = await abrir(acta());
      const editor = f.componentInstance as unknown as ActaInterna;
      expect(editor.editable()).toBe(true);
      editor.formulario.patchValue({ titulo: '  Acta de marzo ', cuerpo: '<p>Texto</p>' });
      editor.formulario.markAsDirty();
      expect(editor.hayCambios()).toBe(true);
      const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(false);
      expect(editor.puedeSalir()).toBe(false);
      expect(confirmar).toHaveBeenCalled();

      const guardado = editor.guardar();
      const put = backend.expectOne(`${API}/actas/a-1`);
      expect(put.request.method).toBe('PUT');
      expect(put.request.body).toEqual({
        titulo: 'Acta de marzo',
        cuerpo: '<p>Texto</p>',
        incluirAsistentes: true,
        version: 3,
      });
      put.flush(acta({ titulo: 'Acta de marzo', cuerpo: '<p>Texto</p>', version: 4 }));
      expect(await guardado).toBe(true);
      expect(editor.aviso()).toBe('secretaria.acta.guardada');
      expect(editor.hayCambios()).toBe(false);
      expect(editor.puedeSalir()).toBe(true);
      confirmar.mockRestore();
    });

    it('si otra persona la cambió, muestra el conflicto', async () => {
      const f = await abrir(acta());
      const editor = f.componentInstance as unknown as ActaInterna;
      const guardado = editor.guardar();
      backend
        .expectOne(`${API}/actas/a-1`)
        .flush({ error: 'conflicto' }, { status: 409, statusText: 'Conflict' });
      expect(await guardado).toBe(false);
      expect(editor.error()).toBe('errores.conflicto');
    });

    it('aprobar pide confirmación con la fecha y después ya no se edita', async () => {
      const f = await abrir(acta());
      const editor = f.componentInstance as unknown as ActaInterna;
      await editor.pedirAprobar();
      expect(editor.confirmar()).toBe('aprobar');
      expect(editor.aprobacion.getRawValue().fecha).toBe(hoyEnMadrid());
      editor.aprobacion.patchValue({ fecha: '2030-04-01', aprobadaEn: ' Junta de abril ' });
      const hecho = editor.aprobar();
      const post = backend.expectOne(`${API}/actas/a-1/aprobar`);
      expect(post.request.body).toEqual({ fecha: '2030-04-01', aprobadaEn: 'Junta de abril' });
      post.flush(
        acta({
          estado: 'APROBADA',
          numero: 1,
          fechaAprobacion: '2030-04-01',
          pdfHuella: 'a'.repeat(64),
        }),
      );
      await hecho;
      await esperar(f);
      expect(editor.editable()).toBe(false);
      expect(editor.formulario.disabled).toBe(true);
      expect(editor.aviso()).toBe('secretaria.acta.aprobada');
      expect(textos(f, 'h1')[0]).toContain('secretaria.actas.numero');
      expect((f.nativeElement as HTMLElement).querySelector('mn-editor-texto')).toBeNull();
      expect((f.nativeElement as HTMLElement).querySelector('mn-texto-formato')).not.toBeNull();
    });

    it('un acta aprobada admite diligencias', async () => {
      const f = await abrir(acta({ estado: 'APROBADA', numero: 2, fechaAprobacion: '2030-04-01' }));
      const editor = f.componentInstance as unknown as ActaInterna;
      await editor.anadirDiligencia(); // vacía: no se envía
      editor.diligencia.patchValue({ texto: ' Corrección ' });
      const hecho = editor.anadirDiligencia();
      const post = backend.expectOne(`${API}/actas/a-1/diligencias`);
      expect(post.request.body).toEqual({ texto: 'Corrección' });
      post.flush(
        acta({
          estado: 'APROBADA',
          numero: 2,
          diligencias: [{ id: 'd-1', texto: 'Corrección', creado: '2030-04-02T10:00:00Z' }],
        }),
      );
      await hecho;
      await esperar(f);
      expect(editor.aviso()).toBe('secretaria.acta.diligencia_anadida');
      expect(textos(f, '.lista p')).toContain('Corrección');
    });

    it('borrar un borrador vuelve al libro', async () => {
      const f = await abrir(acta());
      const editor = f.componentInstance as unknown as ActaInterna;
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const hecho = editor.borrar();
      backend.expectOne((r) => r.url === `${API}/actas/a-1` && r.method === 'DELETE').flush(null);
      await hecho;
      expect(navegar).toHaveBeenCalledWith(['/gestion/secretaria/actas']);
    });

    it('con solo VER se lee sin poder editar', async () => {
      permisos = ['SECRETARIA:VER'];
      const f = await abrir(acta());
      const editor = f.componentInstance as unknown as ActaInterna;
      expect(editor.editable()).toBe(false);
      expect((f.nativeElement as HTMLElement).querySelector('mn-editor-texto')).toBeNull();
      expect(textos(f, 'button').some((t) => t.includes('secretaria.acta.aprobar'))).toBe(false);
    });
  });
});
