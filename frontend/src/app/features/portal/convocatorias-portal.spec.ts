import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { ConvocatoriaPortalPagina } from './convocatoria';
import { ConvocatoriasPortalPagina } from './convocatorias';
import { ConvocatoriaPortal } from './convocatorias-portal.service';

const API = '/api/portal/convocatorias';
// Datos inventados.
function convocatoria(cambios: Partial<ConvocatoriaPortal> = {}): ConvocatoriaPortal {
  return {
    id: 'c-1',
    titulo: 'Junta ordinaria',
    tipoActo: 'Junta ordinaria',
    fecha: '2030-03-10',
    horaPrimera: '20:00:00',
    horaSegunda: '20:30:00',
    primera: '2030-03-10T19:00:00Z',
    lugar: 'Sede',
    observaciones: null,
    puntos: ['Lectura del acta', 'Ruegos y preguntas'],
    estado: 'CONVOCADA',
    miConfirmacion: null,
    puedeConfirmar: true,
    ...cambios,
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function boton(f: ComponentFixture<unknown>, clave: string): HTMLButtonElement | undefined {
  return Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll('button') as NodeListOf<HTMLButtonElement>,
  ).find((b) => b.textContent?.includes(clave));
}

describe('Convocatorias (portal)', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('lista las próximas y las pasadas y enlaza a cada una', async () => {
    const f = TestBed.createComponent(ConvocatoriasPortalPagina);
    f.detectChanges();
    backend.expectOne(API).flush({
      proximas: [convocatoria()],
      pasadas: [convocatoria({ id: 'c-0', titulo: 'Asamblea general', estado: 'CELEBRADA' })],
    });
    await esperar(f);
    const enlaces = Array.from(
      f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
    ).map((a) => a.getAttribute('href'));
    expect(enlaces).toContain('/portal/convocatorias/c-1');
    expect(enlaces).toContain('/portal/convocatorias/c-0');
    expect(f.nativeElement.textContent).toContain('portal.convocatorias.pasadas');
  });

  it('sin convocatorias lo dice', async () => {
    const f = TestBed.createComponent(ConvocatoriasPortalPagina);
    f.detectChanges();
    backend.expectOne(API).flush({ proximas: [], pasadas: [] });
    await esperar(f);
    expect(f.nativeElement.querySelector('a[href="/portal/convocatorias/c-1"]')).toBeNull();
  });

  describe('Detalle', () => {
    async function abrir(c: ConvocatoriaPortal | 'no_encontrada') {
      const f = TestBed.createComponent(ConvocatoriaPortalPagina);
      f.componentRef.setInput('id', 'c-1');
      f.detectChanges();
      const peticion = backend.expectOne(`${API}/c-1`);
      if (c === 'no_encontrada') {
        peticion.flush(
          { error: 'no_encontrado', status: 404 },
          { status: 404, statusText: 'Not Found' },
        );
      } else {
        peticion.flush(c);
      }
      await esperar(f);
      return f;
    }

    it('muestra el orden del día y confirma «Asistiré»', async () => {
      const f = await abrir(convocatoria());
      expect(f.nativeElement.textContent).toContain('Ruegos y preguntas');
      boton(f, 'portal.convocatorias.asistire')!.click();
      const peticion = backend.expectOne(`${API}/c-1/confirmacion`);
      expect(peticion.request.method).toBe('PUT');
      expect(peticion.request.body).toEqual({ confirmacion: 'SI' });
      peticion.flush(convocatoria({ miConfirmacion: 'SI' }));
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.convocatorias.confirmado_SI');
      expect(boton(f, 'portal.convocatorias.asistire')!.getAttribute('aria-pressed')).toBe('true');
    });

    it('una pasada o cancelada no deja confirmar', async () => {
      const f = await abrir(convocatoria({ puedeConfirmar: false, estado: 'CELEBRADA' }));
      expect(boton(f, 'portal.convocatorias.asistire')).toBeUndefined();
      expect(f.nativeElement.textContent).toContain('portal.convocatorias.ya_no_se_confirma');
    });

    it('una que no es mía se muestra como no encontrada', async () => {
      const f = await abrir('no_encontrada');
      expect(f.nativeElement.textContent).toContain('portal.convocatorias.no_encontrada');
    });
  });
});
