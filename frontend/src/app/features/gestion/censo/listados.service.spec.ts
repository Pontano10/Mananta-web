import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { ErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { FILTROS_POR_DEFECTO } from './filtros-censo';
import { ListadosService } from './listados.service';

describe('ListadosService', () => {
  let servicio: ListadosService;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: SesionService, useValue: { recargar: () => Promise.resolve() } },
      ],
    });
    servicio = TestBed.inject(ListadosService);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    vi.restoreAllMocks();
  });

  it('pide el recuento con los filtros y, si se indica, por familia', async () => {
    const espera = servicio.recuento({ ...FILTROS_POR_DEFECTO, edadDesde: 65 }, true);
    const peticion = backend.expectOne((r) => r.url === '/api/censo/recuento');
    expect(peticion.request.params.get('edadDesde')).toBe('65');
    expect(peticion.request.params.get('porFamilia')).toBe('true');
    peticion.flush({ total: 3, sinDireccion: 1, etiquetas: 2, maximo: 5000 });
    expect((await espera).etiquetas).toBe(2);
  });

  it('descarga el listado con las columnas y el título', async () => {
    const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const espera = servicio.listado(FILTROS_POR_DEFECTO, ['NUMERO', 'NOMBRE'], ' Junta ');
    const peticion = backend.expectOne((r) => r.url === '/api/censo/listado');
    expect(peticion.request.params.get('columnas')).toBe('NUMERO,NOMBRE');
    expect(peticion.request.params.get('titulo')).toBe('Junta');
    expect(peticion.request.responseType).toBe('blob');
    peticion.flush(new Blob(['%PDF']), {
      headers: { 'Content-Disposition': "attachment; filename*=UTF-8''listado-2026-12-15.pdf" },
    });
    await espera;
    expect(clic).toHaveBeenCalled();
  });

  it('descarga las etiquetas desde la posición indicada', async () => {
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const espera = servicio.etiquetas(FILTROS_POR_DEFECTO, 5, false);
    const peticion = backend.expectOne((r) => r.url === '/api/censo/etiquetas');
    expect(peticion.request.params.get('inicio')).toBe('5');
    expect(peticion.request.params.has('porFamilia')).toBe(false);
    peticion.flush(new Blob(['%PDF']));
    await espera;
  });

  it('el error de una descarga se lee aunque llegue como fichero', async () => {
    const espera = servicio.listado(FILTROS_POR_DEFECTO, ['NUMERO'], '');
    backend
      .expectOne((r) => r.url === '/api/censo/listado')
      .flush(
        new Blob([JSON.stringify({ error: 'listado_vacio', status: 422 })], {
          type: 'application/problem+json',
        }),
        { status: 422, statusText: 'Unprocessable' },
      );
    await expect(espera).rejects.toMatchObject({
      codigo: 'listado_vacio',
      clave: 'errores.listado_vacio',
    } satisfies Partial<ErrorApi>);
  });
});
