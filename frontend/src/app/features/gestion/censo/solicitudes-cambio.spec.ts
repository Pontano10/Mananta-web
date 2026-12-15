import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { SolicitudDetallePagina } from './solicitud-detalle';
import { SolicitudesCambioPagina } from './solicitudes-cambio';
import { SolicitudDetalle } from './solicitudes.service';

const BASE = '/api/censo/solicitudes';
// Datos inventados.
const HERMANO = {
  id: 'h-1',
  numero: 7,
  nombre: 'Ana',
  apellido1: 'Pérez',
  apellido2: null,
  estado: 'ACTIVO' as const,
};
const DETALLE: SolicitudDetalle = {
  id: 's-1',
  hermano: HERMANO,
  estado: 'PENDIENTE',
  cambios: [
    { campo: 'telefono', actual: '600000000', propuesto: '611222333' },
    { campo: 'provincia', actual: 'Córdoba', propuesto: null },
  ],
  comentario: 'Mi apellido lleva tilde',
  creadaEn: '2026-12-15T10:00:00Z',
  resueltaEn: null,
  motivoRechazo: null,
};

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

describe('Solicitudes de cambio (Gestión)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['CENSO:EDITAR'];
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
            tienePermiso: (p: string) => permisos.includes(p),
            recargar: () => Promise.resolve(),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('la lista empieza por las pendientes y enlaza a cada una', async () => {
    const f = TestBed.createComponent(SolicitudesCambioPagina);
    f.detectChanges();
    const peticion = backend.expectOne((r) => r.url === BASE);
    expect(peticion.request.params.get('estado')).toBe('PENDIENTE');
    peticion.flush({
      elementos: [
        {
          id: 's-1',
          hermano: HERMANO,
          estado: 'PENDIENTE',
          campos: ['telefono'],
          conComentario: true,
          creadaEn: '2026-12-15T10:00:00Z',
          resueltaEn: null,
        },
      ],
      pagina: 0,
      tamano: 50,
      total: 1,
    });
    await esperar(f);
    const enlace = f.nativeElement.querySelector('.lista a') as HTMLAnchorElement;
    expect(enlace.getAttribute('href')).toBe('/gestion/censo/solicitudes/s-1');
    expect(enlace.textContent).toContain('Pérez, Ana');
    expect(enlace.textContent).toContain('censo.campo.telefono');
  });

  it('con «Todas» no filtra por estado', async () => {
    const f = TestBed.createComponent(SolicitudesCambioPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === BASE)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('censo.solicitudes.vacio');
    (f.componentInstance as unknown as { cambiarFiltro: (v: string) => void }).cambiarFiltro(
      'TODAS',
    );
    const peticion = backend.expectOne((r) => r.url === BASE);
    expect(peticion.request.params.has('estado')).toBe(false);
    peticion.flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
  });

  describe('Detalle', () => {
    async function abrir(detalle = DETALLE): Promise<ComponentFixture<SolicitudDetallePagina>> {
      const f = TestBed.createComponent(SolicitudDetallePagina);
      f.componentRef.setInput('id', 's-1');
      f.detectChanges();
      backend.expectOne(`${BASE}/s-1`).flush(structuredClone(detalle));
      await esperar(f);
      return f;
    }

    const boton = (f: ComponentFixture<unknown>, clave: string) =>
      Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
        (b) => b.textContent?.includes(clave),
      );

    it('muestra lo actual y lo propuesto, y «quitar» si se vacía', async () => {
      const f = await abrir();
      const filas = Array.from(
        f.nativeElement.querySelectorAll('tbody tr') as NodeListOf<HTMLElement>,
      );
      expect(filas[0].textContent).toContain('600000000');
      expect(filas[0].textContent).toContain('611222333');
      expect(filas[1].textContent).toContain('censo.solicitudes.quitar');
      expect(f.nativeElement.textContent).toContain('Mi apellido lleva tilde');
    });

    it('aplicar pide confirmación', async () => {
      const f = await abrir();
      boton(f, 'censo.solicitudes.aplicar')!.click();
      f.detectChanges();
      boton(f, 'censo.solicitudes.si_aplicar')!.click();
      const peticion = backend.expectOne(`${BASE}/s-1/aplicar`);
      expect(peticion.request.method).toBe('POST');
      peticion.flush({ ...DETALLE, estado: 'APLICADA', resueltaEn: '2026-12-15T11:00:00Z' });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('censo.solicitudes.aplicada');
      expect(boton(f, 'censo.solicitudes.aplicar')).toBeUndefined();
    });

    it('rechazar exige motivo', async () => {
      const f = await abrir();
      boton(f, 'censo.solicitudes.rechazar')!.click();
      f.detectChanges();
      const interna = f.componentInstance as unknown as {
        motivo: { setValue: (v: object) => void };
        rechazar: () => Promise<void>;
      };
      await interna.rechazar();
      backend.expectNone(`${BASE}/s-1/rechazar`);
      interna.motivo.setValue({ motivo: ' Trae el DNI ' });
      const envio = interna.rechazar();
      const peticion = backend.expectOne(`${BASE}/s-1/rechazar`);
      expect(peticion.request.body).toEqual({ motivo: 'Trae el DNI' });
      peticion.flush({ ...DETALLE, estado: 'RECHAZADA', motivoRechazo: 'Trae el DNI' });
      await envio;
    });

    it('sin CENSO:EDITAR no ofrece aplicar ni rechazar', async () => {
      permisos = ['CENSO:VER'];
      const f = await abrir();
      expect(boton(f, 'censo.solicitudes.aplicar')).toBeUndefined();
      expect(boton(f, 'censo.solicitudes.rechazar')).toBeUndefined();
    });
  });
});
