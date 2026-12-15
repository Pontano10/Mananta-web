import { HttpResponse, HttpHeaders, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { nombreDeDescarga } from '../../../shared/descarga/descarga';
import { ImportacionService, informeDeError } from './importacion.service';

describe('ImportacionService', () => {
  let servicio: ImportacionService;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    servicio = TestBed.inject(ImportacionService);
    backend = TestBed.inject(HttpTestingController);
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:prueba');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
  });

  afterEach(() => {
    backend.verify();
    vi.restoreAllMocks();
  });

  it('exporta con los filtros de la lista y guarda el fichero con su nombre', async () => {
    const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const espera = servicio.exportar({
      buscar: ' ruiz ',
      estado: 'ACTIVO',
      orden: 'NOMBRE',
      categoria: 'c1',
    });
    const peticion = backend.expectOne((r) => r.url === '/api/censo/exportacion');
    expect(peticion.request.params.get('buscar')).toBe('ruiz');
    expect(peticion.request.params.get('estado')).toBe('ACTIVO');
    expect(peticion.request.params.get('orden')).toBe('NOMBRE');
    expect(peticion.request.params.get('categoria')).toBe('c1');
    expect(peticion.request.responseType).toBe('blob');
    peticion.flush(new Blob(['x']), {
      headers: { 'Content-Disposition': "attachment; filename*=UTF-8''censo-2026-12-15.xlsx" },
    });
    await espera;
    expect(clic).toHaveBeenCalled();
  });

  it('sin filtros opcionales no los envía', async () => {
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const espera = servicio.exportar({
      buscar: '',
      estado: 'TODOS',
      orden: 'NUMERO',
      categoria: null,
    });
    const peticion = backend.expectOne((r) => r.url === '/api/censo/exportacion');
    expect(peticion.request.params.has('buscar')).toBe(false);
    expect(peticion.request.params.has('categoria')).toBe(false);
    peticion.flush(new Blob(['x']));
    await espera;
  });

  it('lee el nombre del fichero de la cabecera', () => {
    const respuesta = (cabecera: string | null) =>
      new HttpResponse<Blob>({
        headers: cabecera
          ? new HttpHeaders({ 'Content-Disposition': cabecera })
          : new HttpHeaders(),
      });
    expect(
      nombreDeDescarga(respuesta("attachment; filename*=UTF-8''plantilla%20censo.xlsx"), 'x'),
    ).toBe('plantilla censo.xlsx');
    expect(nombreDeDescarga(respuesta('attachment; filename="censo.xlsx"'), 'x')).toBe(
      'censo.xlsx',
    );
    expect(nombreDeDescarga(respuesta(null), 'por-defecto.xlsx')).toBe('por-defecto.xlsx');
  });

  it('saca el informe del cuerpo de un error', () => {
    expect(informeDeError({ informe: { nuevas: 1 } })).toEqual({ nuevas: 1 });
    expect(informeDeError({ error: 'x' })).toBeNull();
    expect(informeDeError(undefined)).toBeNull();
  });
});
