import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { BehaviorSubject } from 'rxjs';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Reserva } from './reservas.service';
import { SolicitudesReservaPagina } from './solicitudes';

const API = '/api/reservas/solicitudes';

// Datos inventados.
function reserva(cambios: Partial<Reserva> = {}): Reserva {
  return {
    id: 'r1',
    espacioId: 'e1',
    espacioNombre: 'Cuartel',
    franjaNombre: 'Mañana',
    tipoFranja: 'MEDIO_DIA',
    fecha: '2099-03-14',
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    importe: 20,
    uso: 'Comida de hermandad',
    personas: 40,
    estado: 'PENDIENTE',
    motivo: null,
    sinCoste: false,
    hermanoId: 'h1',
    hermanoNumero: 12,
    hermanoNombre: 'Ana Pérez',
    creado: '2099-03-01T10:00:00Z',
    resuelta: null,
    reciboId: null,
    chocaConAprobada: false,
    reciboPorRevisar: false,
    version: 0,
    ...cambios,
  };
}

function pagina(elementos: Reserva[]) {
  return { elementos, total: elementos.length, pagina: 0, tamano: 50 };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function texto(f: ComponentFixture<unknown>): string {
  return (f.nativeElement as HTMLElement).textContent ?? '';
}

function boton(f: ComponentFixture<unknown>, clave: string): HTMLButtonElement | undefined {
  return Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
  ).find((b) => b.textContent?.trim().startsWith(clave));
}

describe('Solicitudes de reserva (S37)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;

  beforeEach(() => {
    permisos = ['RESERVAS:EDITAR'];
    params = new BehaviorSubject(convertToParamMap({}));
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        { provide: ActivatedRoute, useFactory: () => ({ queryParamMap: params }) },
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('lista las pendientes con quién pide y aprueba sin coste', async () => {
    const f = TestBed.createComponent(SolicitudesReservaPagina);
    f.detectChanges();
    const lista = backend.expectOne((r) => r.url === API);
    expect(lista.request.params.get('estado')).toBe('PENDIENTE');
    lista.flush(pagina([reserva()]));
    await esperar(f);
    expect(texto(f)).toContain('Cuartel');
    expect(texto(f)).toContain('Comida de hermandad');

    boton(f, 'reservas.solicitudes.aprobar')!.click();
    await esperar(f);
    expect(texto(f)).toContain('reservas.solicitudes.confirmar_aprobar');
    const sinCoste = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.confirmacion input[type="checkbox"]',
    )!;
    sinCoste.checked = true;
    sinCoste.dispatchEvent(new Event('change'));
    await esperar(f);
    boton(f, 'reservas.solicitudes.confirmar_aprobar_si')!.click();
    const aprobar = backend.expectOne(`${API}/r1/aprobar`);
    expect(aprobar.request.body).toEqual({ version: 0, sinCoste: true });
    aprobar.flush(reserva({ estado: 'APROBADA', sinCoste: true }));
    await esperar(f);
    backend.expectOne((r) => r.url === API).flush(pagina([]));
    await esperar(f);
    expect(texto(f)).toContain('reservas.solicitudes.aprobada');
    expect(texto(f)).toContain('reservas.solicitudes.vacio_pendientes');
  });

  it('no envía un rechazo sin motivo y no deja aprobar la que choca', async () => {
    const f = TestBed.createComponent(SolicitudesReservaPagina);
    f.detectChanges();
    backend.expectOne((r) => r.url === API).flush(pagina([reserva({ chocaConAprobada: true })]));
    await esperar(f);
    expect(texto(f)).toContain('reservas.solicitudes.choca');
    expect(boton(f, 'reservas.solicitudes.aprobar')!.disabled).toBe(true);

    boton(f, 'reservas.solicitudes.rechazar')!.click();
    await esperar(f);
    boton(f, 'reservas.solicitudes.confirmar_rechazar_si')!.click();
    await esperar(f);
    backend.expectNone(`${API}/r1/rechazar`);
    expect(texto(f)).toContain('reservas.solicitudes.motivo_obligatorio');

    const motivo = (f.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>('textarea')!;
    motivo.value = 'Ese día hay cabildo';
    motivo.dispatchEvent(new Event('input'));
    boton(f, 'reservas.solicitudes.confirmar_rechazar_si')!.click();
    const rechazar = backend.expectOne(`${API}/r1/rechazar`);
    expect(rechazar.request.body).toEqual({ version: 0, motivo: 'Ese día hay cabildo' });
    rechazar.flush(reserva({ estado: 'RECHAZADA' }));
    await esperar(f);
    backend.expectOne((r) => r.url === API).flush(pagina([]));
    await esperar(f);
  });

  it('avisa si al cancelar el recibo queda para Tesorería', async () => {
    params.next(convertToParamMap({ estado: 'APROBADA' }));
    const f = TestBed.createComponent(SolicitudesReservaPagina);
    f.detectChanges();
    const lista = backend.expectOne((r) => r.url === API);
    expect(lista.request.params.get('estado')).toBe('APROBADA');
    lista.flush(pagina([reserva({ estado: 'APROBADA', version: 1 })]));
    await esperar(f);
    boton(f, 'reservas.solicitudes.cancelar')!.click();
    await esperar(f);
    const motivo = (f.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>('textarea')!;
    motivo.value = 'Obras';
    motivo.dispatchEvent(new Event('input'));
    boton(f, 'reservas.solicitudes.confirmar_cancelar_si')!.click();
    backend
      .expectOne(`${API}/r1/cancelar`)
      .flush({ reserva: reserva({ estado: 'CANCELADA' }), reciboPorRevisar: true });
    await esperar(f);
    backend.expectOne((r) => r.url === API).flush(pagina([]));
    await esperar(f);
    expect(texto(f)).toContain('reservas.solicitudes.cancelada_recibo');
  });

  it('filtra las de recibo por revisar y las marca como revisadas (E8)', async () => {
    permisos = ['RESERVAS:EDITAR'];
    params.next(convertToParamMap({ estado: 'POR_REVISAR' }));
    const f = TestBed.createComponent(SolicitudesReservaPagina);
    f.detectChanges();
    const lista = backend.expectOne((r) => r.url === API);
    expect(lista.request.params.get('reciboPorRevisar')).toBe('true');
    expect(lista.request.params.get('estado')).toBeNull();
    lista.flush(pagina([reserva({ estado: 'CANCELADA', reciboPorRevisar: true, version: 2 })]));
    await esperar(f);
    expect(texto(f)).toContain('reservas.solicitudes.por_revisar_etiqueta');
    boton(f, 'reservas.solicitudes.marcar_revisado')!.click();
    backend
      .expectOne(`${API}/r1/recibo-revisado`)
      .flush(reserva({ estado: 'CANCELADA', reciboPorRevisar: false }));
    await esperar(f);
    backend.expectOne((r) => r.url === API).flush(pagina([]));
    await esperar(f);
    expect(texto(f)).toContain('reservas.solicitudes.revisado');
    expect(texto(f)).toContain('reservas.solicitudes.vacio_por_revisar');
  });

  it('el botón Aprobar desactivado explica por qué (E8)', async () => {
    const f = TestBed.createComponent(SolicitudesReservaPagina);
    f.detectChanges();
    backend.expectOne((r) => r.url === API).flush(pagina([reserva({ chocaConAprobada: true })]));
    await esperar(f);
    const aprobar = boton(f, 'reservas.solicitudes.aprobar')!;
    expect(aprobar.getAttribute('aria-describedby')).toBe('choca-r1');
    expect((f.nativeElement as HTMLElement).querySelector('#choca-r1')).not.toBeNull();
  });

  it('con solo VER no hay botones', async () => {
    permisos = ['RESERVAS:VER'];
    const f = TestBed.createComponent(SolicitudesReservaPagina);
    f.detectChanges();
    backend.expectOne((r) => r.url === API).flush(pagina([reserva()]));
    await esperar(f);
    expect(boton(f, 'reservas.solicitudes.aprobar')).toBeUndefined();
    expect(boton(f, 'reservas.solicitudes.rechazar')).toBeUndefined();
  });
});
