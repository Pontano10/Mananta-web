import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Renumeracion } from './censo.service';
import { RenumerarPagina } from './renumerar';

const API = '/api/censo/renumeracion';

// Datos inventados.
const PROPUESTA: Renumeracion = {
  huella: 'a'.repeat(64),
  total: 3,
  cambios: [
    {
      id: 'h1',
      nombre: 'Ana',
      apellido1: 'Pérez',
      apellido2: null,
      estado: 'ACTIVO',
      numeroActual: 7,
      numeroNuevo: 1,
    },
    {
      id: 'h2',
      nombre: 'Luis',
      apellido1: 'García',
      apellido2: null,
      estado: 'BAJA',
      numeroActual: 1,
      numeroNuevo: 3,
    },
  ],
};
const HECHA: Renumeracion = { huella: 'a'.repeat(64), total: 3, cambios: [] };

interface Interna {
  pedirConfirmacion: () => void;
  renumerar: () => Promise<void>;
}

describe('RenumerarPagina', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
        { provide: SesionService, useValue: { yo: signal(null), tienePermiso: () => true } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function abrir(propuesta = PROPUESTA): Promise<ComponentFixture<RenumerarPagina>> {
    const f = TestBed.createComponent(RenumerarPagina);
    f.detectChanges();
    backend.expectOne(API).flush(propuesta);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  const interna = (f: ComponentFixture<RenumerarPagina>) =>
    f.componentInstance as unknown as Interna;

  it('muestra solo los números que cambian, sin tocar nada', async () => {
    const f = await abrir();
    const filas = f.nativeElement.querySelectorAll('tbody tr');
    expect(filas).toHaveLength(2);
    expect(filas[0].textContent).toContain('Pérez, Ana');
    expect(filas[1].textContent).toContain('censo.estado.BAJA');
    backend.expectNone((r) => r.method === 'POST');
  });

  it('pide confirmación y envía la huella de la vista previa', async () => {
    const f = await abrir();
    interna(f).pedirConfirmacion();
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('censo.renumerar.confirmar');

    const hecho = interna(f).renumerar();
    const peticion = backend.expectOne((r) => r.url === API && r.method === 'POST');
    expect(peticion.request.body).toEqual({ huella: PROPUESTA.huella });
    peticion.flush(HECHA);
    await hecho;
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('censo.renumerar.hecho');
    expect(f.nativeElement.textContent).toContain('censo.renumerar.sin_cambios');
  });

  it('si el censo cambió entre medias, lo dice y trae la propuesta nueva', async () => {
    const f = await abrir();
    const hecho = interna(f).renumerar();
    backend
      .expectOne((r) => r.url === API && r.method === 'POST')
      .flush({ error: 'renumeracion_desactualizada' }, { status: 409, statusText: 'Conflict' });
    await new Promise((r) => setTimeout(r));
    backend.expectOne((r) => r.url === API && r.method === 'GET').flush(HECHA);
    await hecho;
    f.detectChanges();
    expect(f.nativeElement.querySelector('[role="alert"]').textContent).toContain(
      'errores.renumeracion_desactualizada',
    );
  });

  it('con el censo ya ordenado no ofrece renumerar', async () => {
    const f = await abrir(HECHA);
    expect(f.nativeElement.textContent).toContain('censo.renumerar.sin_cambios');
    expect(f.nativeElement.querySelector('button')).toBeNull();
  });
});
