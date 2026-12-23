import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { PrivacidadPortalPagina } from './privacidad';
import { ClausulaPrivacidad } from './portal.service';

// Datos inventados.
const CLAUSULA: ClausulaPrivacidad = {
  responsable: 'Cofradía de prueba',
  cif: 'G00000000',
  domicilio: 'Calle Mayor 1, 14500, Puente Genil',
  contacto: 'secretaria@ejemplo.test',
  tipo: 'COFRADIA',
  modulosOpcionales: ['DONATIVOS'],
  encargado: 'Mananta',
  contactoEncargado: null,
};

describe('PrivacidadPortalPagina', () => {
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

  it('muestra la entidad y solo las finalidades de los módulos que usa', async () => {
    const f = TestBed.createComponent(PrivacidadPortalPagina);
    f.detectChanges();
    backend.expectOne('/api/entidad/privacidad/clausula').flush(CLAUSULA);
    await new Promise((r) => setTimeout(r));
    await f.whenStable();
    f.detectChanges();

    const texto = f.nativeElement.textContent as string;
    expect(texto).toContain('secretaria@ejemplo.test');
    expect(texto).toContain('G00000000');
    expect(texto).toContain('portal.privacidad.finalidades.donativos');
    expect(texto).not.toContain('portal.privacidad.finalidades.reservas');
    expect(texto).toContain('portal.privacidad.base.cofradia');
    const aepd = f.nativeElement.querySelector(
      'a[href="https://www.aepd.es"]',
    ) as HTMLAnchorElement;
    expect(aepd.rel).toContain('noopener');
  });
});
