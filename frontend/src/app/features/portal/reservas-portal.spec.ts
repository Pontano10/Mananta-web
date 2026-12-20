import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import {
  Espacio,
  Franja,
  Reserva,
  diaSemana,
  seSolapan,
  tramo,
} from '../gestion/reservas/reservas.service';
import { hoyMadrid } from '../gestion/reservas/solicitudes';
import { ReservaNuevaPagina } from './reserva-nueva';
import { ReservasPortalPagina } from './reservas';
import { horasDeInicio, importeEstimado } from './reservas-portal.service';

const API = '/api/reservas/portal';

// Datos inventados.
function franja(cambios: Partial<Franja> = {}): Franja {
  return {
    id: 'f-manana',
    nombre: 'Mañana',
    tipo: 'MEDIO_DIA',
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    duracionMinHoras: null,
    duracionMaxHoras: null,
    dias: [1, 2, 3, 4, 5, 6, 7],
    coste: 20,
    version: 0,
    ...cambios,
  };
}

function espacio(cambios: Partial<Espacio> = {}): Espacio {
  return {
    id: 'e1',
    nombre: 'Cuartel',
    descripcion: null,
    aforo: 80,
    normas: 'Dejarlo limpio.',
    antelacionMinDias: 2,
    antelacionMaxDias: 180,
    archivado: false,
    numFranjas: 2,
    franjas: [
      franja(),
      franja({
        id: 'f-horas',
        nombre: 'Por horas',
        tipo: 'HORAS',
        horaInicio: '10:00:00',
        horaFin: '22:00:00',
        duracionMinHoras: 1,
        duracionMaxHoras: 4,
        coste: 5,
      }),
    ],
    version: 0,
    ...cambios,
  };
}

function reserva(cambios: Partial<Reserva> = {}): Reserva {
  return {
    id: 'r1',
    espacioId: 'e1',
    espacioNombre: 'Cuartel',
    franjaNombre: 'Mañana',
    tipoFranja: 'MEDIO_DIA',
    fecha: '2026-03-14',
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    importe: 20,
    uso: 'Comida de hermandad',
    personas: null,
    estado: 'PENDIENTE',
    motivo: null,
    sinCoste: false,
    hermanoId: null,
    hermanoNumero: null,
    hermanoNombre: null,
    creado: '2026-03-01T10:00:00Z',
    resuelta: null,
    reciboId: null,
    chocaConAprobada: false,
    reciboPorRevisar: false,
    version: 0,
    ...cambios,
  };
}

/** Un día dentro de la antelación (hoy + 10). */
function diaPermitido(): string {
  const [a, m, d] = hoyMadrid().split('-').map(Number);
  return new Date(Date.UTC(a, m - 1, d + 10)).toISOString().slice(0, 10);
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
  ).find((b) => b.textContent?.includes(clave));
}

function elegir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const el = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement | HTMLSelectElement>(
    selector,
  )!;
  el.value = valor;
  el.dispatchEvent(new Event(el instanceof HTMLTextAreaElement ? 'input' : 'change'));
}

describe('Ayudas de reservas (S37)', () => {
  it('calcula el importe: coste fijo, por horas o gratis', () => {
    expect(importeEstimado(20, null)).toBe(20);
    expect(importeEstimado(5, 3)).toBe(15);
    expect(importeEstimado(null, 3)).toBeNull();
  });

  it('ofrece horas de inicio en tramos de 15 minutos que caben en la ventana', () => {
    expect(horasDeInicio('10:00', '12:00', 1)).toEqual([
      '10:00',
      '10:15',
      '10:30',
      '10:45',
      '11:00',
    ]);
    expect(horasDeInicio('10:00', '12:00', 3)).toEqual([]);
  });

  it('detecta solapes: el día completo choca con todo y los tramos contiguos no', () => {
    expect(seSolapan(tramo(null, null), tramo('09:00', '14:00'))).toBe(true);
    expect(seSolapan(tramo('09:00', '14:00'), tramo('14:00', '16:00'))).toBe(false);
    expect(seSolapan(tramo('09:00', '14:00'), tramo('13:00', '15:00'))).toBe(true);
    expect(diaSemana('2026-03-14')).toBe(6);
  });
});

describe('Reservas en el portal (S37)', () => {
  let backend: HttpTestingController;
  let router: Router;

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
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
  });

  afterEach(() => backend.verify());

  it('lista mis reservas y cancela una pendiente tras confirmarlo', async () => {
    const f = TestBed.createComponent(ReservasPortalPagina);
    f.detectChanges();
    backend
      .expectOne(`${API}/mias`)
      .flush([
        reserva(),
        reserva({ id: 'r2', estado: 'RECHAZADA', motivo: 'Ese día hay cabildo' }),
      ]);
    await esperar(f);
    expect(texto(f)).toContain('Cuartel');
    expect(texto(f)).toContain('reservas.estados.RECHAZADA');
    // Solo la pendiente se puede cancelar.
    const botones = Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).filter(
      (b) => b.textContent?.includes('portal.reservas.cancelar'),
    );
    expect(botones).toHaveLength(1);
    botones[0].click();
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.confirmar_cancelar');
    boton(f, 'portal.reservas.confirmar_si')!.click();
    const cancelar = backend.expectOne(`${API}/r1/cancelar`);
    expect(cancelar.request.method).toBe('POST');
    cancelar.flush(reserva({ estado: 'CANCELADA' }));
    await esperar(f);
    backend.expectOne(`${API}/mias`).flush([reserva({ estado: 'CANCELADA' })]);
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.cancelada');
  });

  it('sin ficha lo explica en vez de dar error', async () => {
    const f = TestBed.createComponent(ReservasPortalPagina);
    f.detectChanges();
    backend
      .expectOne(`${API}/mias`)
      .flush({ error: 'sin_ficha', status: 404 }, { status: 404, statusText: 'Not Found' });
    await esperar(f);
    expect(texto(f)).toContain('portal.sin_ficha');
    expect(texto(f)).not.toContain('portal.reservas.pedir');
  });

  it('pide por horas: enseña lo ocupado, calcula el importe y envía sin datos del hermano', async () => {
    const f = TestBed.createComponent(ReservaNuevaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/espacios`).flush([espacio()]);
    await esperar(f);
    // Un solo espacio: ya viene elegido y se ven sus normas.
    expect(texto(f)).toContain('Dejarlo limpio.');
    const dia = diaPermitido();
    elegir(f, '#reserva-fecha', dia);
    backend
      .expectOne((r) => r.url === `${API}/espacios/e1/ocupacion` && r.params.get('desde') === dia)
      .flush([{ fecha: dia, horaInicio: '09:00:00', horaFin: '14:00:00' }]);
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.ese_dia');

    // La mañana choca con lo ocupado: no deja enviar.
    elegir(f, 'input[value="f-manana"]', 'f-manana');
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.choca');
    expect(boton(f, 'portal.reservas.enviar')!.disabled).toBe(true);

    // Por horas, de 15:00 a 18:00: 3 × 5 €.
    elegir(f, 'input[value="f-horas"]', 'f-horas');
    await esperar(f);
    elegir(f, '#reserva-horas', '3');
    await esperar(f);
    elegir(f, '#reserva-hora', '15:00');
    elegir(f, '#reserva-uso', 'Ensayo de la banda');
    await esperar(f);
    expect(texto(f)).not.toContain('portal.reservas.choca');
    expect(texto(f)).toContain('portal.reservas.importe');

    // Sin aceptar las normas no se envía.
    boton(f, 'portal.reservas.enviar')!.click();
    await esperar(f);
    backend.expectNone(API);
    expect(texto(f)).toContain('portal.reservas.falta_normas');

    const acepta = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type="checkbox"]',
    )!;
    acepta.checked = true;
    acepta.dispatchEvent(new Event('change'));
    await esperar(f);
    boton(f, 'portal.reservas.enviar')!.click();
    const post = backend.expectOne(API);
    expect(post.request.body).toEqual({
      espacioId: 'e1',
      franjaId: 'f-horas',
      fecha: dia,
      horaInicio: '15:00',
      horas: 3,
      uso: 'Ensayo de la banda',
      personas: null,
      aceptaNormas: true,
    });
    post.flush(reserva());
    await esperar(f);
    expect(router.navigate).toHaveBeenCalledWith(['/portal/reservas'], {
      state: { aviso: 'portal.reservas.enviada' },
    });
  });

  it('muestra el error del servidor si el espacio se ha ocupado entretanto', async () => {
    const f = TestBed.createComponent(ReservaNuevaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/espacios`).flush([espacio({ normas: null })]);
    await esperar(f);
    const dia = diaPermitido();
    elegir(f, '#reserva-fecha', dia);
    backend.expectOne((r) => r.url === `${API}/espacios/e1/ocupacion`).flush([]);
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.libre');
    elegir(f, 'input[value="f-manana"]', 'f-manana');
    elegir(f, '#reserva-uso', 'Comida');
    await esperar(f);
    boton(f, 'portal.reservas.enviar')!.click();
    backend
      .expectOne(API)
      .flush({ error: 'ocupado', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('errores.ocupado');
  });

  it('mientras comprueba el día no dice «libre» y, si falla, lo dice y deja reintentar (E8)', async () => {
    const f = TestBed.createComponent(ReservaNuevaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/espacios`).flush([espacio({ normas: null })]);
    await esperar(f);
    const dia = diaPermitido();
    elegir(f, '#reserva-fecha', dia);
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.comprobando');
    expect(texto(f)).not.toContain('portal.reservas.libre');
    backend
      .expectOne((r) => r.url === `${API}/espacios/e1/ocupacion`)
      .flush({ error: 'error_interno' }, { status: 500, statusText: 'Error' });
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.ocupacion_error');
    expect(texto(f)).not.toContain('portal.reservas.libre');
    boton(f, 'portal.reservas.reintentar')!.click();
    backend.expectOne((r) => r.url === `${API}/espacios/e1/ocupacion`).flush([]);
    await esperar(f);
    expect(texto(f)).toContain('portal.reservas.libre');
  });

  it('enlaza cada error con su campo y lleva el foco al primero (E8)', async () => {
    const f = TestBed.createComponent(ReservaNuevaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/espacios`).flush([espacio({ normas: null })]);
    await esperar(f);
    const raiz = f.nativeElement as HTMLElement;
    document.body.appendChild(raiz);
    vi.useFakeTimers({ toFake: ['setTimeout'] });
    try {
      boton(f, 'portal.reservas.enviar')!.click();
      f.detectChanges();
      vi.runAllTimers();
    } finally {
      vi.useRealTimers();
    }
    const fecha = raiz.querySelector<HTMLInputElement>('#reserva-fecha')!;
    expect(document.activeElement).toBe(fecha);
    expect(fecha.getAttribute('aria-invalid')).toBe('true');
    expect(fecha.getAttribute('aria-describedby')).toContain('reserva-error-fecha');
    expect(raiz.querySelector('#reserva-error-fecha')).not.toBeNull();
    expect(raiz.querySelector('#reserva-uso')!.getAttribute('aria-describedby')).toBe(
      'reserva-uso-ayuda reserva-error-uso',
    );
    raiz.remove();
  });
});
