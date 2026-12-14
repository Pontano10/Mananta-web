import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { InvitacionesEntidad } from './invitaciones-entidad';
import { fechaHora, Invitacion } from './invitaciones.service';

const API = '/api/plataforma/entidades/e1/invitaciones';

type ConParche<K extends string> = Record<K, { patchValue: (valor: object) => void }>;

const PENDIENTE: Invitacion = {
  id: 'i1',
  email: 'ana@example.test',
  nombre: 'Ana Pérez',
  perfiles: ['ADMINISTRADOR'],
  estado: 'PENDIENTE',
  envio: 'ENVIADA',
  error: null,
  creado: '2026-12-14T10:00:00Z',
  enviado: '2026-12-14T10:00:01Z',
  caduca: '2027-01-13T10:00:00Z',
  aceptado: null,
};

describe('Plataforma: invitaciones del Administrador', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      plataforma: {
        entidades: { cancelar: 'Cancelar' },
        invitaciones: {
          vacio: 'Todavía no se ha invitado a nadie.',
          revisar: 'Revisa el correo antes de invitar.',
          enviada: 'Invitación enviada.',
          en_cola: 'Invitación guardada.',
          anulada: 'Invitación anulada.',
          confirmar_anular: 'Se anulará la invitación a {{email}}. ¿Seguro?',
          estado: { PENDIENTE: 'Pendiente', ANULADO: 'Anulada' },
          envio: { ENVIADA: 'Correo enviado', ENVIANDO: 'Enviando el correo…' },
        },
      },
      errores: { invitacion_duplicada: 'Ya hay una invitación pendiente para ese correo.' },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function estable<T>(fixture: ComponentFixture<T>) {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function crear(lista: Invitacion[]) {
    const fixture = TestBed.createComponent(InvitacionesEntidad);
    fixture.componentRef.setInput('entidad', 'e1');
    fixture.detectChanges();
    backend.expectOne(API).flush(lista);
    await estable(fixture);
    return fixture;
  }

  function formulario(fixture: ComponentFixture<InvitacionesEntidad>) {
    return (fixture.componentInstance as unknown as ConParche<'formulario'>).formulario;
  }

  function enviar(fixture: ComponentFixture<InvitacionesEntidad>) {
    fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
  }

  function boton(fixture: ComponentFixture<InvitacionesEntidad>, texto: string): HTMLButtonElement {
    const botones: HTMLButtonElement[] = Array.from(
      fixture.nativeElement.querySelectorAll('button'),
    );
    const encontrado = botones.find((b) => b.textContent?.includes(texto));
    if (!encontrado) throw new Error(`No hay botón «${texto}»`);
    return encontrado;
  }

  it('sin invitaciones lo dice', async () => {
    const fixture = await crear([]);
    expect(fixture.nativeElement.textContent).toContain('Todavía no se ha invitado a nadie.');
  });

  it('invita con el correo sin espacios y el nombre vacío como nulo, y recarga la lista', async () => {
    const fixture = await crear([]);
    formulario(fixture).patchValue({ email: ' ana@example.test ', nombre: '  ' });

    enviar(fixture);
    const peticion = backend.expectOne((r) => r.url === API && r.method === 'POST');
    expect(peticion.request.body).toEqual({ email: 'ana@example.test', nombre: null });
    peticion.flush(PENDIENTE);
    await estable(fixture);
    backend.expectOne((r) => r.url === API && r.method === 'GET').flush([PENDIENTE]);
    await estable(fixture);

    expect(fixture.nativeElement.textContent).toContain('Invitación enviada.');
    expect(fixture.nativeElement.textContent).toContain('Ana Pérez');
    expect(fixture.nativeElement.textContent).toContain('Pendiente');
  });

  it('no envía con un correo no válido', async () => {
    const fixture = await crear([]);
    formulario(fixture).patchValue({ email: 'no-es-un-correo' });

    enviar(fixture);
    await estable(fixture);

    backend.expectNone((r) => r.method === 'POST');
    expect(fixture.nativeElement.textContent).toContain('Revisa el correo antes de invitar.');
  });

  it('muestra el error de invitación duplicada', async () => {
    const fixture = await crear([]);
    formulario(fixture).patchValue({ email: 'ana@example.test' });

    enviar(fixture);
    backend
      .expectOne((r) => r.method === 'POST')
      .flush({ error: 'invitacion_duplicada' }, { status: 409, statusText: 'Conflict' });
    await estable(fixture);

    expect(fixture.nativeElement.textContent).toContain(
      'Ya hay una invitación pendiente para ese correo.',
    );
  });

  it('anular pide confirmación antes de enviar', async () => {
    const fixture = await crear([PENDIENTE]);

    boton(fixture, 'plataforma.invitaciones.anular').click();
    await estable(fixture);
    backend.expectNone((r) => r.method === 'DELETE');
    expect(fixture.nativeElement.textContent).toContain(
      'Se anulará la invitación a ana@example.test. ¿Seguro?',
    );

    boton(fixture, 'plataforma.invitaciones.si_anular').click();
    backend
      .expectOne((r) => r.url === `${API}/i1` && r.method === 'DELETE')
      .flush({ ...PENDIENTE, estado: 'ANULADO' });
    await estable(fixture);
    backend
      .expectOne((r) => r.url === API && r.method === 'GET')
      .flush([{ ...PENDIENTE, estado: 'ANULADO' }]);
    await estable(fixture);

    expect(fixture.nativeElement.textContent).toContain('Invitación anulada.');
    expect(fixture.nativeElement.textContent).toContain('Anulada');
  });

  it('reenviar llama a su ruta', async () => {
    const fixture = await crear([PENDIENTE]);

    boton(fixture, 'plataforma.invitaciones.reenviar').click();
    backend
      .expectOne((r) => r.url === `${API}/i1/reenviar` && r.method === 'POST')
      .flush({ ...PENDIENTE, id: 'i2', envio: 'ENVIANDO' });
    await estable(fixture);
    backend.expectOne((r) => r.url === API && r.method === 'GET').flush([]);
    await estable(fixture);

    expect(fixture.nativeElement.textContent).toContain('Invitación guardada.');
  });

  it('las fechas se muestran en la hora de Madrid', () => {
    expect(fechaHora('2026-07-01T22:30:00Z')).toContain('2/7/26');
    expect(fechaHora('2026-07-01T22:30:00Z')).toContain('0:30');
    expect(fechaHora(null)).toBe('');
  });
});
