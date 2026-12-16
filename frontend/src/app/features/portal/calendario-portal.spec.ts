import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { Evento } from '../../shared/calendario/calendario';
import { CalendarioPortalPagina } from './calendario';
import { EventoPortalPagina } from './evento';

const API = '/api/portal/calendario';
// Datos inventados.
const EVENTO: Evento = {
  id: 'e-1',
  titulo: 'Triduo',
  tipoActo: { id: 't-1', nombre: 'Culto' },
  inicio: '2030-02-26T23:00:00Z',
  fin: '2030-03-01T23:00:00Z',
  todoElDia: true,
  fechaInicio: '2030-02-27',
  horaInicio: null,
  fechaFin: '2030-03-01',
  horaFin: null,
  lugar: 'Parroquia',
  descripcion: 'Primera línea\nSegunda línea',
  visibilidad: 'TODOS',
  cancelado: true,
};

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

describe('Calendario (portal)', () => {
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

  it('pide mis eventos del mes y los enlaza a su detalle', async () => {
    const f = TestBed.createComponent(CalendarioPortalPagina);
    f.componentRef.setInput('vista', 'lista');
    f.componentRef.setInput('fecha', '2030-03-05');
    f.detectChanges();
    const peticion = backend.expectOne((r) => r.url === API);
    expect(peticion.request.params.get('desde')).toBe('2030-03-01');
    expect(peticion.request.params.get('hasta')).toBe('2030-03-31');
    peticion.flush([EVENTO]);
    await esperar(f);
    const enlace = f.nativeElement.querySelector('.eventos a') as HTMLAnchorElement;
    expect(enlace.getAttribute('href')).toBe('/portal/calendario/e-1');
    expect(f.nativeElement.textContent).toContain('calendario.cancelado');
  });

  it('si falla, ofrece reintentar', async () => {
    const f = TestBed.createComponent(CalendarioPortalPagina);
    f.componentRef.setInput('fecha', '2030-03-05');
    f.detectChanges();
    backend
      .expectOne((r) => r.url === API)
      .flush({ error: 'error_interno' }, { status: 500, statusText: 'Error' });
    await esperar(f);
    const reintentar = f.nativeElement.querySelector('mn-estado-contenido button') as HTMLElement;
    reintentar.click();
    backend.expectOne((r) => r.url === API).flush([]);
    await esperar(f);
    expect(f.nativeElement.querySelector('mn-estado-contenido')).toBeNull();
  });

  it('el detalle muestra fechas, lugar, descripción y que está cancelado', async () => {
    const f = TestBed.createComponent(EventoPortalPagina);
    f.componentRef.setInput('id', 'e-1');
    f.detectChanges();
    backend.expectOne(`${API}/e-1`).flush(EVENTO);
    await esperar(f);
    const texto = f.nativeElement.textContent as string;
    expect(f.nativeElement.querySelector('h1').textContent).toContain('Triduo');
    expect(texto).toContain('calendario.evento_cancelado');
    expect(texto).toContain('calendario.del_al');
    expect(texto).toContain('Parroquia');
    expect(f.nativeElement.querySelector('.descripcion').textContent).toContain('Segunda línea');
    const volver = f.nativeElement.querySelector('a') as HTMLAnchorElement;
    expect(volver.getAttribute('href')).toBe('/portal/calendario?fecha=2030-02-27');
  });

  it('un evento que no me corresponde se ve como «no encontrado»', async () => {
    const f = TestBed.createComponent(EventoPortalPagina);
    f.componentRef.setInput('id', 'e-9');
    f.detectChanges();
    backend
      .expectOne(`${API}/e-9`)
      .flush({ error: 'no_encontrado' }, { status: 404, statusText: 'Not Found' });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('portal.calendario.no_encontrado');
  });
});
