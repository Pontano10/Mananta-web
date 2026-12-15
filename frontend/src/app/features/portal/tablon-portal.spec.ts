import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { AnuncioPortalPagina } from './anuncio';
import { TablonPortalPagina } from './tablon';

const API = '/api/portal/tablon';
// Datos inventados.
const RESUMEN = {
  id: 'a-1',
  titulo: 'Cabildo de cuentas',
  extracto: 'El sábado a las 20:00…',
  publicadoEn: '2026-12-15T10:00:00Z',
  caducaEl: null,
  adjuntos: 1,
};

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

describe('Tablón (portal)', () => {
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

  it('lista mis anuncios con su extracto', async () => {
    const f = TestBed.createComponent(TablonPortalPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: [RESUMEN], pagina: 0, tamano: 20, total: 1 });
    await esperar(f);
    const enlace = f.nativeElement.querySelector('article h2 a') as HTMLAnchorElement;
    expect(enlace.getAttribute('href')).toBe('/portal/tablon/a-1');
    expect(f.nativeElement.textContent).toContain('El sábado a las 20:00…');
  });

  it('sin anuncios lo dice', async () => {
    const f = TestBed.createComponent(TablonPortalPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: [], pagina: 0, tamano: 20, total: 0 });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('portal.tablon.vacio');
  });

  it('el detalle pinta el texto con formato saneado y los adjuntos', async () => {
    const f = TestBed.createComponent(AnuncioPortalPagina);
    f.componentRef.setInput('id', 'a-1');
    f.detectChanges();
    backend.expectOne(`${API}/a-1`).flush({
      ...RESUMEN,
      cuerpoHtml: '<p>Hola <strong>hermanos</strong></p><img src=x onerror="alert(1)">',
      adjuntos: [{ id: 'f-1', nombre: 'orden.pdf', tipoMime: 'application/pdf', tamano: 2048 }],
    });
    await esperar(f);
    const cuerpo = f.nativeElement.querySelector('mn-texto-formato') as HTMLElement;
    expect(cuerpo.innerHTML).toContain('<strong>hermanos</strong>');
    expect(cuerpo.innerHTML).not.toContain('onerror');
    expect(f.nativeElement.querySelector('h1').textContent).toContain('Cabildo de cuentas');
    expect(f.nativeElement.textContent).toContain('orden.pdf (2 KB)');
  });

  it('un anuncio que no me corresponde se explica como no encontrado', async () => {
    const f = TestBed.createComponent(AnuncioPortalPagina);
    f.componentRef.setInput('id', 'otro');
    f.detectChanges();
    backend
      .expectOne(`${API}/otro`)
      .flush({ error: 'no_encontrado' }, { status: 404, statusText: 'Not Found' });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('portal.tablon.no_encontrado');
  });
});
