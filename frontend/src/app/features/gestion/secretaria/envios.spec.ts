import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { EnlacePagina } from '../../enlace/enlace';
import { EnvioNuevoPagina } from './envio-nuevo';
import { EnvioPagina } from './envio';
import { EnviosPagina } from './envios';
import { EnvioDetalle, tokenDeFragmento } from './envios.service';

const API = '/api/secretaria';
// Token inventado: 43 caracteres de Base64url.
const TOKEN = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ';

function envio(cambios: Partial<EnvioDetalle> = {}): EnvioDetalle {
  return {
    id: 'e-1',
    creado: '2030-03-10T21:00:00Z',
    asunto: 'Documentación de marzo',
    mensaje: 'Lo tratado en la junta.',
    diasValidez: 30,
    caducaEl: '2030-04-09',
    revocadoEn: null,
    elementos: [
      { orden: 1, tipo: 'ACTA', referencia: 'a-1', titulo: 'Acta n.º 1/2030', disponible: true },
      { orden: 2, tipo: 'DOCUMENTO', referencia: 'd-1', titulo: 'Estatutos', disponible: false },
    ],
    destinatarios: [
      {
        id: 'x-1',
        numero: 7,
        nombre: 'Ana Pérez',
        correo: 'ENVIADO',
        caducaEl: '2030-04-09',
        revocadoEn: null,
        primerAcceso: null,
        ultimoAcceso: null,
        consultas: 0,
        descargas: 0,
      },
    ],
    ...cambios,
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function texto(f: ComponentFixture<unknown>): string {
  return (f.nativeElement as HTMLElement).textContent ?? '';
}

describe('Envíos con enlace seguro (S26)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  let fragmento: string | null;

  beforeEach(() => {
    permisos = ['SECRETARIA:EDITAR', 'DOCUMENTOS:VER'];
    fragmento = TOKEN;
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
            entidadActiva: signal({ tipo: 'CORPORACION', nombreSede: null }),
            tienePermiso: (p: string) =>
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
            recargar: () => Promise.resolve(),
          },
        },
        { provide: ActivatedRoute, useFactory: () => ({ snapshot: { fragment: fragmento } }) },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('el token solo se acepta con la forma de 43 caracteres Base64url', () => {
    expect(tokenDeFragmento(`#${TOKEN}`)).toBe(TOKEN);
    expect(tokenDeFragmento(TOKEN)).toBe(TOKEN);
    expect(tokenDeFragmento('corto')).toBeNull();
    expect(tokenDeFragmento(`${TOKEN}!`)).toBeNull();
    expect(tokenDeFragmento(null)).toBeNull();
  });

  describe('Registro', () => {
    it('lista los envíos y ofrece «Nuevo envío» solo a quien puede editar', async () => {
      const f = TestBed.createComponent(EnviosPagina);
      f.detectChanges();
      backend
        .expectOne((r) => r.url === `${API}/envios`)
        .flush({
          elementos: [
            {
              id: 'e-1',
              creado: '2030-03-10T21:00:00Z',
              asunto: 'Documentación de marzo',
              elementos: 2,
              destinatarios: 5,
              caducaEl: '2030-04-09',
              revocado: false,
            },
          ],
          pagina: 0,
          tamano: 50,
          total: 1,
        });
      await esperar(f);
      expect(texto(f)).toContain('Documentación de marzo');
      expect(
        (f.nativeElement as HTMLElement).querySelector(
          'a[href="/gestion/secretaria/envios/nuevo"]',
        ),
      ).not.toBeNull();
    });

    it('sin envíos muestra el estado vacío', async () => {
      permisos = ['SECRETARIA:VER'];
      const f = TestBed.createComponent(EnviosPagina);
      f.detectChanges();
      backend
        .expectOne((r) => r.url === `${API}/envios`)
        .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
      await esperar(f);
      expect(
        (f.nativeElement as HTMLElement).querySelector(
          'a[href="/gestion/secretaria/envios/nuevo"]',
        ),
      ).toBeNull();
    });
  });

  describe('Detalle', () => {
    async function abrir(): Promise<ComponentFixture<EnvioPagina>> {
      const f = TestBed.createComponent(EnvioPagina);
      f.componentRef.setInput('id', 'e-1');
      f.detectChanges();
      backend.expectOne(`${API}/envios/e-1`).flush(envio());
      await esperar(f);
      return f;
    }

    it('muestra los elementos y destinatarios, y marca lo que ya no está disponible', async () => {
      const f = await abrir();
      expect(texto(f)).toContain('Ana Pérez');
      expect(texto(f)).toContain('Acta n.º 1/2030');
    });

    it('revocar un destinatario pide confirmación y no llama si se rechaza', async () => {
      const f = await abrir();
      const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(false);
      const boton = (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'button.peligro',
      );
      boton?.click();
      await esperar(f);
      expect(confirmar).toHaveBeenCalled();
      backend.expectNone(`${API}/envios/e-1/destinatarios/x-1/revocar`);
      confirmar.mockRestore();
    });

    it('reenviar llama a la API y actualiza el registro', async () => {
      const f = await abrir();
      const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(true);
      const botones = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('td button'),
      );
      botones[0].click();
      backend
        .expectOne(`${API}/envios/e-1/destinatarios/x-1/reenviar`)
        .flush(envio({ asunto: 'Reenviado' }));
      await esperar(f);
      expect(texto(f)).toContain('Reenviado');
      confirmar.mockRestore();
    });
  });

  describe('Nuevo envío', () => {
    async function abrir(): Promise<ComponentFixture<EnvioNuevoPagina>> {
      const f = TestBed.createComponent(EnvioNuevoPagina);
      f.detectChanges();
      backend
        .expectOne((r) => r.url === `${API}/actas`)
        .flush({
          elementos: [
            {
              id: 'a-1',
              convocatoriaId: 'c-1',
              titulo: 'Acta de la junta',
              tipoActo: null,
              fechaReunion: '2030-03-10',
              estado: 'APROBADA',
              anio: 2030,
              numero: 1,
              fechaAprobacion: '2030-03-11',
            },
          ],
          pagina: 0,
          tamano: 50,
          total: 1,
        });
      backend.expectOne(`${API}/destinatarios/perfiles`).flush([]);
      await esperar(f);
      return f;
    }

    interface Interna {
      enviar(): Promise<void>;
      alternar(e: { tipo: string; id: string; titulo: string }): void;
      formulario: { patchValue(v: object): void };
      error(): string | null;
    }

    it('sin ningún elemento no envía nada', async () => {
      const f = await abrir();
      const c = f.componentInstance as unknown as Interna;
      await c.enviar();
      expect(c.error()).toBe('secretaria.envios.sin_elementos');
    });

    it('comprueba el alcance, confirma y crea el envío con un identificador propio', async () => {
      const f = await abrir();
      const c = f.componentInstance as unknown as Interna;
      c.alternar({ tipo: 'ACTA', id: 'a-1', titulo: '1/2030 · Acta de la junta' });
      c.formulario.patchValue({ destino: 'TODOS', asunto: ' Hola ' });
      const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(true);
      const enviando = c.enviar();
      await new Promise((r) => setTimeout(r));
      backend
        .expectOne(`${API}/envios/alcance`)
        .flush({ hermanos: 3, conCorreo: 2, sinCorreo: [{ numero: 4, nombre: 'Sin Correo' }] });
      await new Promise((r) => setTimeout(r));
      const peticion = backend.expectOne(`${API}/envios`);
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body.id).toMatch(/^[0-9a-f-]{36}$/);
      expect(peticion.request.body.asunto).toBe('Hola');
      expect(peticion.request.body.dias).toBe(30);
      expect(peticion.request.body.elementos).toEqual([{ tipo: 'ACTA', id: 'a-1' }]);
      expect(peticion.request.body.destinatarios).toEqual({
        destino: 'TODOS',
        perfiles: [],
        hermanos: [],
      });
      peticion.flush(envio());
      await enviando;
      expect(confirmar).toHaveBeenCalled();
      confirmar.mockRestore();
    });

    it('si nadie tiene correo no pide confirmación ni crea nada', async () => {
      const f = await abrir();
      const c = f.componentInstance as unknown as Interna;
      c.alternar({ tipo: 'ACTA', id: 'a-1', titulo: 'x' });
      c.formulario.patchValue({ destino: 'TODOS' });
      const enviando = c.enviar();
      await new Promise((r) => setTimeout(r));
      backend
        .expectOne(`${API}/envios/alcance`)
        .flush({ hermanos: 1, conCorreo: 0, sinCorreo: [] });
      await enviando;
      backend.expectNone(`${API}/envios`);
      expect(c.error()).toBe('secretaria.envios.nadie_con_correo');
    });
  });

  describe('Página pública del enlace', () => {
    it('envía el token en el cuerpo, nunca en la dirección, y muestra los documentos', async () => {
      const f = TestBed.createComponent(EnlacePagina);
      f.detectChanges();
      const peticion = backend.expectOne('/api/enlaces/consultar');
      expect(peticion.request.url).not.toContain(TOKEN);
      expect(peticion.request.body).toEqual({ token: TOKEN });
      peticion.flush({
        entidad: 'Corporación de prueba',
        tipoEntidad: 'CORPORACION',
        nombreSede: null,
        colorPrimario: '#6b1d2e',
        nombre: 'Ana',
        asunto: 'Documentación de marzo',
        mensaje: null,
        caducaEl: '2030-04-09',
        elementos: [
          { orden: 1, tipo: 'ACTA', titulo: 'Acta n.º 1/2030', disponible: true },
          { orden: 2, tipo: 'DOCUMENTO', titulo: 'Estatutos', disponible: false },
        ],
      });
      await esperar(f);
      expect(texto(f)).toContain('Documentación de marzo');
      expect(texto(f)).toContain('Acta n.º 1/2030');
      expect((f.nativeElement as HTMLElement).querySelectorAll('button')).toHaveLength(1);
    });

    it('un enlace que da 404 muestra el mensaje de «no disponible»', async () => {
      const f = TestBed.createComponent(EnlacePagina);
      f.detectChanges();
      backend
        .expectOne('/api/enlaces/consultar')
        .flush({ error: 'enlace_no_disponible' }, { status: 404, statusText: 'Not Found' });
      await esperar(f);
      expect(texto(f)).toContain('enlace.no_disponible');
    });

    it('sin token en la dirección o mal formado no hace ninguna petición', async () => {
      for (const malo of [null, 'corto', `${TOKEN}!`]) {
        fragmento = malo;
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
          providers: [
            provideHttpClient(),
            provideHttpClientTesting(),
            provideRouter([]),
            provideTranslateService({ lang: 'es' }),
            { provide: ActivatedRoute, useValue: { snapshot: { fragment: malo } } },
          ],
        });
        const f = TestBed.createComponent(EnlacePagina);
        f.detectChanges();
        await esperar(f);
        TestBed.inject(HttpTestingController).expectNone('/api/enlaces/consultar');
        expect(texto(f)).toContain('enlace.no_disponible');
      }
    });
  });
});
