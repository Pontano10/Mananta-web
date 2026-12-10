import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  CanActivateFn,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { erroresInterceptor } from '../api/interceptores';
import { Navegador } from '../navegacion/navegador';
import { permisoGuard, sesionGuard, superAdminGuard } from './guardas';
import { SesionService } from './sesion.service';
import { SiPermiso } from './si-permiso';
import { Yo, cumplePermiso } from './yo';

const HERMANO: Yo = {
  usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
  superAdmin: false,
  entidadActiva: { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' },
  permisos: ['CENSO:VER', 'TESORERIA:EDITAR'],
};

describe('cumplePermiso', () => {
  it('EDITAR incluye VER, pero VER no incluye EDITAR', () => {
    expect(cumplePermiso(['TESORERIA:EDITAR'], 'TESORERIA:VER')).toBe(true);
    expect(cumplePermiso(['TESORERIA:EDITAR'], 'TESORERIA:EDITAR')).toBe(true);
    expect(cumplePermiso(['CENSO:VER'], 'CENSO:VER')).toBe(true);
    expect(cumplePermiso(['CENSO:VER'], 'CENSO:EDITAR')).toBe(false);
  });

  it('no concede nada con permisos de otro módulo o mal escritos', () => {
    expect(cumplePermiso(['CENSO:EDITAR'], 'TESORERIA:VER')).toBe(false);
    expect(cumplePermiso(['CENSO:EDITAR'], 'CENSO')).toBe(false);
    expect(cumplePermiso(['CENSO:EDITAR'], 'CENSO:BORRAR')).toBe(false);
    expect(cumplePermiso([], 'CENSO:VER')).toBe(false);
  });
});

describe('SesionService y guardas', () => {
  let backend: HttpTestingController;
  let sesion: SesionService;
  const navegador = { irALogin: vi.fn(), ir: vi.fn() };

  beforeEach(() => {
    navegador.irALogin.mockReset();
    navegador.ir.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        { provide: Navegador, useValue: navegador },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    sesion = TestBed.inject(SesionService);
  });

  afterEach(() => backend.verify());

  const responderYo = (yo: Yo | null) => {
    const peticion = backend.expectOne('/api/yo');
    if (yo) peticion.flush(yo);
    else peticion.flush(null, { status: 401, statusText: 'Unauthorized' });
  };

  const ejecutar = (guarda: CanActivateFn) =>
    TestBed.runInInjectionContext(
      () =>
        guarda({} as ActivatedRouteSnapshot, { url: '/x' } as RouterStateSnapshot) as Promise<
          boolean | UrlTree
        >,
    );

  it('pide /api/yo una sola vez y expone la sesión', async () => {
    const a = sesion.asegurarCargada();
    const b = sesion.asegurarCargada();
    expect(sesion.cargada()).toBe(false);
    responderYo(HERMANO);
    expect(await a).toEqual(HERMANO);
    expect(await b).toEqual(HERMANO);
    expect(sesion.cargada()).toBe(true);
    expect(sesion.autenticado()).toBe(true);
    expect(sesion.entidadActiva()?.nombre).toBe('Corporación Los Apóstoles');
    expect(sesion.tienePermiso('TESORERIA:VER')).toBe(true);
    expect(sesion.tienePermiso('CENSO:EDITAR')).toBe(false);
  });

  it('sin sesión (401 en /api/yo) queda anónima y no lleva al login', async () => {
    const carga = sesion.asegurarCargada();
    responderYo(null);
    expect(await carga).toBeNull();
    expect(sesion.cargada()).toBe(true);
    expect(sesion.autenticado()).toBe(false);
    expect(navegador.irALogin).not.toHaveBeenCalled();
  });

  it('salir cierra la sesión en el BFF y va al cierre de auth-server', async () => {
    const carga = sesion.asegurarCargada();
    responderYo(HERMANO);
    await carga;

    const salida = sesion.salir();
    const peticion = backend.expectOne('/api/salir');
    expect(peticion.request.method).toBe('POST');
    peticion.flush({ url: 'https://id.example.test/auth-server/logout?client_id=mananta-web' });
    await salida;

    expect(sesion.autenticado()).toBe(false);
    expect(await sesion.asegurarCargada()).toBeNull();
    expect(navegador.ir).toHaveBeenCalledWith(
      'https://id.example.test/auth-server/logout?client_id=mananta-web',
    );
  });

  it('si el cierre falla, la sesión sigue abierta y no se navega', async () => {
    const carga = sesion.asegurarCargada();
    responderYo(HERMANO);
    await carga;

    const salida = sesion.salir();
    backend.expectOne('/api/salir').flush(null, { status: 500, statusText: 'Error' });

    await expect(salida).rejects.toBeTruthy();
    expect(sesion.autenticado()).toBe(true);
    expect(navegador.ir).not.toHaveBeenCalled();
  });

  it('sesionGuard deja pasar con sesión', async () => {
    const resultado = ejecutar(sesionGuard);
    responderYo(HERMANO);
    expect(await resultado).toBe(true);
  });

  it('sesionGuard sin sesión lleva al login', async () => {
    const resultado = ejecutar(sesionGuard);
    responderYo(null);
    expect(await resultado).toBe(false);
    expect(navegador.irALogin).toHaveBeenCalledOnce();
  });

  it('permisoGuard sin el permiso lleva a «sin permiso»', async () => {
    const resultado = ejecutar(permisoGuard('CENSO:EDITAR'));
    responderYo(HERMANO);
    const arbol = await resultado;
    expect(TestBed.inject(Router).serializeUrl(arbol as UrlTree)).toBe('/sin-permiso');
  });

  it('permisoGuard con el permiso deja pasar; sin sesión lleva al login', async () => {
    const conPermiso = ejecutar(permisoGuard('TESORERIA:VER'));
    responderYo(HERMANO);
    expect(await conPermiso).toBe(true);

    sesion = TestBed.inject(SesionService);
    void sesion.recargar();
    responderYo(null);
    expect(await ejecutar(permisoGuard('TESORERIA:VER'))).toBe(false);
    expect(navegador.irALogin).toHaveBeenCalledOnce();
  });

  it('superAdminGuard solo deja pasar al SuperAdmin', async () => {
    const hermano = ejecutar(superAdminGuard);
    responderYo(HERMANO);
    expect(TestBed.inject(Router).serializeUrl((await hermano) as UrlTree)).toBe('/sin-permiso');

    void sesion.recargar();
    responderYo({ ...HERMANO, superAdmin: true });
    expect(await ejecutar(superAdminGuard)).toBe(true);
  });
});

@Component({
  imports: [SiPermiso],
  template: `<p *mnSiPermiso="'TESORERIA:VER'" class="tesoreria"></p>
    <p *mnSiPermiso="'CENSO:EDITAR'" class="censo"></p>`,
})
class ConDirectiva {}

describe('Directiva mnSiPermiso', () => {
  it('muestra solo lo permitido y reacciona al cargar la sesión', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(ConDirectiva);
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.tesoreria')).toBeNull();

    const carga = TestBed.inject(SesionService).asegurarCargada();
    TestBed.inject(HttpTestingController).expectOne('/api/yo').flush(HERMANO);
    await carga;
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.tesoreria')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('.censo')).toBeNull();
  });
});
