import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { DocumentosPortalPagina } from './documentos';

const API = '/api/portal/documentos';
// Datos inventados.
const DOCUMENTO = {
  id: 'd-1',
  titulo: 'Estatutos',
  descripcion: 'Aprobados en cabildo',
  carpetaId: null,
  nombre: 'estatutos.pdf',
  tipoMime: 'application/pdf',
  tamano: 4096,
  version: 2,
  actualizado: '2026-12-15T10:00:00Z',
};

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

describe('Documentos (portal)', () => {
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

  async function abrir(documentos: unknown[]): Promise<ComponentFixture<DocumentosPortalPagina>> {
    const f = TestBed.createComponent(DocumentosPortalPagina);
    f.detectChanges();
    backend.expectOne(`${API}/carpetas`).flush([{ id: 'c-1', nombre: 'Actas', padreId: null }]);
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: documentos, pagina: 0, tamano: 50, total: documentos.length });
    await esperar(f);
    return f;
  }

  it('muestra las carpetas con algo para mí y los documentos con su descarga', async () => {
    const f = await abrir([DOCUMENTO]);
    const carpeta = f.nativeElement.querySelector('.carpetas a') as HTMLAnchorElement;
    expect(carpeta.getAttribute('href')).toBe('/portal/documentos?carpeta=c-1');
    expect(f.nativeElement.textContent).toContain('Estatutos');
    expect(f.nativeElement.textContent).toContain('Aprobados en cabildo');
    expect(f.nativeElement.textContent).toContain('documentos.tipos.pdf');

    const descargar = f.nativeElement.querySelector('.documentos button') as HTMLButtonElement;
    descargar.click();
    const peticion = backend.expectOne(`${API}/d-1/descarga`);
    expect(peticion.request.responseType).toBe('blob');
    peticion.flush(new Blob(['x']), {
      headers: { 'Content-Disposition': 'attachment; filename="estatutos.pdf"' },
    });
    await esperar(f);
  });

  it('si la descarga ya no me corresponde, lo explica', async () => {
    const f = await abrir([DOCUMENTO]);
    (f.nativeElement.querySelector('.documentos button') as HTMLButtonElement).click();
    backend.expectOne(`${API}/d-1/descarga`).flush(
      new Blob([JSON.stringify({ error: 'no_encontrado' })], {
        type: 'application/problem+json',
      }),
      {
        status: 404,
        statusText: 'Not Found',
      },
    );
    await esperar(f);
    await esperar(f);
    expect(f.nativeElement.querySelector('[role="alert"]')?.textContent).toContain(
      'errores.no_encontrado',
    );
  });

  it('sin nada para mí, lo dice', async () => {
    const f = TestBed.createComponent(DocumentosPortalPagina);
    f.detectChanges();
    backend.expectOne(`${API}/carpetas`).flush([]);
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('portal.documentos.vacio');
  });
});
