import {
  HttpClient,
  HttpContext,
  provideHttpClient,
  withInterceptors,
  withXsrfConfiguration,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { Navegador } from '../navegacion/navegador';
import { ErrorApi } from './error-api';
import { SIN_REDIRECCION_401, credencialesInterceptor, erroresInterceptor } from './interceptores';

describe('Interceptores HTTP', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  const navegador = { irALogin: vi.fn() };

  beforeEach(() => {
    navegador.irALogin.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        // Misma configuración que app.config.ts.
        provideHttpClient(
          withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
          withInterceptors([credencialesInterceptor, erroresInterceptor]),
        ),
        provideHttpClientTesting(),
        { provide: Navegador, useValue: navegador },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    document.cookie = 'XSRF-TOKEN=token-csrf-de-prueba; path=/';
  });

  afterEach(() => {
    backend.verify();
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
  });

  describe('CSRF', () => {
    for (const metodo of ['POST', 'PUT', 'PATCH', 'DELETE']) {
      it(`añade X-XSRF-TOKEN en ${metodo} al mismo origen`, () => {
        http.request(metodo, '/api/recurso', { body: {} }).subscribe();
        const peticion = backend.expectOne('/api/recurso');
        expect(peticion.request.headers.get('X-XSRF-TOKEN')).toBe('token-csrf-de-prueba');
        peticion.flush({});
      });
    }

    it('no la añade en GET', () => {
      http.get('/api/recurso').subscribe();
      const peticion = backend.expectOne('/api/recurso');
      expect(peticion.request.headers.has('X-XSRF-TOKEN')).toBe(false);
      peticion.flush({});
    });

    it('no envía el token ni credenciales a otro dominio', () => {
      http.post('https://otro.example/api', {}).subscribe();
      const peticion = backend.expectOne('https://otro.example/api');
      expect(peticion.request.headers.has('X-XSRF-TOKEN')).toBe(false);
      expect(peticion.request.withCredentials).toBe(false);
      peticion.flush({});
    });
  });

  it('envía credenciales (cookie de sesión) al mismo origen', () => {
    http.get('/api/recurso').subscribe();
    const peticion = backend.expectOne('/api/recurso');
    expect(peticion.request.withCredentials).toBe(true);
    peticion.flush({});
  });

  it('un 401 lleva al login', async () => {
    const respuesta = firstValueFrom(http.get('/api/privado'));
    backend.expectOne('/api/privado').flush(null, { status: 401, statusText: 'Unauthorized' });
    await expect(respuesta).rejects.toMatchObject({ estado: 401 });
    expect(navegador.irALogin).toHaveBeenCalledOnce();
  });

  it('un 401 marcado con SIN_REDIRECCION_401 no lleva al login', async () => {
    const contexto = new HttpContext().set(SIN_REDIRECCION_401, true);
    const respuesta = firstValueFrom(http.get('/api/yo', { context: contexto }));
    backend.expectOne('/api/yo').flush(null, { status: 401, statusText: 'Unauthorized' });
    await expect(respuesta).rejects.toMatchObject({ estado: 401 });
    expect(navegador.irALogin).not.toHaveBeenCalled();
  });

  it('un 403 solo_administrador se queda en la pantalla para mostrar el mensaje', async () => {
    const router = TestBed.inject(Router);
    const navegar = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const respuesta = firstValueFrom(http.put('/api/entidad/usuarios/1/perfiles', {}));
    backend
      .expectOne('/api/entidad/usuarios/1/perfiles')
      .flush(
        { error: 'solo_administrador', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );
    await expect(respuesta).rejects.toMatchObject({
      estado: 403,
      clave: 'errores.solo_administrador',
    });
    expect(navegar).not.toHaveBeenCalled();
  });

  it('un 403 recarga los permisos y lleva a «sin permiso»', async () => {
    const router = TestBed.inject(Router);
    const navegar = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const respuesta = firstValueFrom(http.delete('/api/recurso/1'));
    backend
      .expectOne('/api/recurso/1')
      .flush({ error: 'sin_permiso', status: 403 }, { status: 403, statusText: 'Forbidden' });
    await expect(respuesta).rejects.toMatchObject({ estado: 403, clave: 'errores.sin_permiso' });
    // La matriz pudo cambiar mientras tanto: se vuelve a pedir /api/yo antes de navegar (S14).
    expect(navegar).not.toHaveBeenCalled();
    backend.expectOne('/api/yo').flush({ permisos: [] });
    await vi.waitFor(() => expect(navegar).toHaveBeenCalledWith('/sin-permiso'));
    expect(navegador.irALogin).not.toHaveBeenCalled();
  });

  for (const [estado, codigo] of [
    [403, 'entidad_suspendida'],
    [409, 'sin_entidad_activa'],
  ] as const) {
    it(`${codigo} recarga la sesión y lleva a elegir entidad`, async () => {
      const router = TestBed.inject(Router);
      const navegar = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      const respuesta = firstValueFrom(http.get('/api/censo'));
      backend
        .expectOne('/api/censo')
        .flush({ error: codigo, status: estado }, { status: estado, statusText: 'x' });
      await expect(respuesta).rejects.toMatchObject({ estado, codigo, clave: `errores.${codigo}` });

      backend.expectOne('/api/yo').flush(null, { status: 401, statusText: 'Unauthorized' });
      await vi.waitFor(() => expect(navegar).toHaveBeenCalledWith('/elegir-entidad'));
      expect(navegar).not.toHaveBeenCalledWith('/sin-permiso');
    });
  }

  it('los errores del cambio de entidad no navegan: los trata quien lo pide', async () => {
    const router = TestBed.inject(Router);
    const navegar = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const respuesta = firstValueFrom(http.put('/api/yo/entidad-activa', { entidadId: 'x' }));
    backend
      .expectOne('/api/yo/entidad-activa')
      .flush({ error: 'entidad_suspendida' }, { status: 403, statusText: 'Forbidden' });
    await expect(respuesta).rejects.toMatchObject({ codigo: 'entidad_suspendida' });
    expect(navegar).not.toHaveBeenCalled();
  });

  it('convierte un ProblemDetail en un error con mensaje traducible', async () => {
    const respuesta = firstValueFrom(http.post('/api/hermanos', {}));
    backend.expectOne('/api/hermanos').flush(
      {
        type: 'about:blank',
        title: 'Hay datos que no son válidos.',
        status: 422,
        error: 'validacion',
        campos: [{ campo: 'dni', mensaje: 'no es válido' }],
      },
      { status: 422, statusText: 'Unprocessable Content' },
    );
    const error: ErrorApi = await respuesta.then(
      () => {
        throw new Error('debía fallar');
      },
      (e: ErrorApi) => e,
    );
    expect(error).toEqual({
      estado: 422,
      codigo: 'validacion',
      clave: 'errores.validacion',
      detalle: undefined,
      campos: [{ campo: 'dni', mensaje: 'no es válido' }],
      cuerpo: expect.objectContaining({ error: 'validacion' }),
    });
    expect(navegador.irALogin).not.toHaveBeenCalled();
  });
});
