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
import {
  entidadElegidaGuard,
  moduloGuard,
  permisoGuard,
  sesionGuard,
  superAdminGuard,
} from './guardas';
import { SesionService } from './sesion.service';
import { SiPermiso } from './si-permiso';
import { Yo, cumplePermiso } from './yo';

const HERMANO: Yo = {
  usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
  superAdmin: false,
  entidadActiva: { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' },
  entidades: [{ id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' }],
  permisos: ['CENSO:VER', 'TESORERIA:EDITAR'],
  modulos: ['RESERVAS'],
};

/** Pertenece a dos entidades y aún no ha elegido. */
const DE_DOS: Yo = {
  ...HERMANO,
  entidadActiva: null,
  entidades: [
    { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' },
    { id: 'e2', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' },
  ],
  permisos: [],
  modulos: [],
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

  it('moduloGuard deja pasar a un módulo activo y da «no encontrado» si está desactivado', async () => {
    const activo = ejecutar(moduloGuard('RESERVAS'));
    responderYo({ ...HERMANO, permisos: [...HERMANO.permisos, 'RESERVAS:VER'] });
    expect(await activo).toBe(true);
    expect(sesion.moduloActivo('RESERVAS')).toBe(true);
    expect(sesion.moduloActivo('DONATIVOS')).toBe(false);

    const arbol = await ejecutar(moduloGuard('DONATIVOS'));
    expect(TestBed.inject(Router).serializeUrl(arbol as UrlTree)).toBe('/no-encontrado');
  });

  it('moduloGuard con el módulo activo pero sin permiso en la matriz da «sin permiso»', async () => {
    const arbol = ejecutar(moduloGuard('RESERVAS'));
    responderYo(HERMANO);
    expect(TestBed.inject(Router).serializeUrl((await arbol) as UrlTree)).toBe('/sin-permiso');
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

  it('con varias entidades y ninguna activa hay que elegir; con una o ninguna, no', async () => {
    const carga = sesion.asegurarCargada();
    responderYo(DE_DOS);
    await carga;
    expect(sesion.debeElegirEntidad()).toBe(true);
    expect(sesion.entidades()).toHaveLength(2);

    void sesion.recargar();
    responderYo(HERMANO);
    await sesion.asegurarCargada();
    expect(sesion.debeElegirEntidad()).toBe(false);

    void sesion.recargar();
    responderYo({ ...HERMANO, entidadActiva: null, entidades: [] });
    await sesion.asegurarCargada();
    expect(sesion.debeElegirEntidad()).toBe(false);
  });

  it('cambiarEntidad hace PUT con el id y adopta el Yo que devuelve el backend', async () => {
    const carga = sesion.asegurarCargada();
    responderYo(DE_DOS);
    await carga;

    const cambio = sesion.cambiarEntidad('e2');
    const peticion = backend.expectOne('/api/yo/entidad-activa');
    expect(peticion.request.method).toBe('PUT');
    expect(peticion.request.body).toEqual({ entidadId: 'e2' });
    peticion.flush({ ...DE_DOS, entidadActiva: DE_DOS.entidades[1] });
    await cambio;

    expect(sesion.entidadActiva()?.nombre).toBe('Cofradía del Silencio');
    expect(sesion.debeElegirEntidad()).toBe(false);
    // No vuelve a pedir /api/yo: ya tiene la sesión al día.
    await sesion.asegurarCargada();
  });

  it('si el cambio de entidad falla, la entidad activa no cambia', async () => {
    const carga = sesion.asegurarCargada();
    responderYo(HERMANO);
    await carga;

    const cambio = sesion.cambiarEntidad('otra');
    backend
      .expectOne('/api/yo/entidad-activa')
      .flush({ error: 'no_encontrado' }, { status: 404, statusText: 'Not Found' });

    await expect(cambio).rejects.toMatchObject({ codigo: 'no_encontrado' });
    expect(sesion.entidadActiva()?.id).toBe('e1');
  });

  it('entidadElegidaGuard lleva a elegir entidad solo si hace falta', async () => {
    const sinElegir = ejecutar(entidadElegidaGuard);
    responderYo(DE_DOS);
    expect(TestBed.inject(Router).serializeUrl((await sinElegir) as UrlTree)).toBe(
      '/elegir-entidad',
    );

    void sesion.recargar();
    responderYo(HERMANO);
    expect(await ejecutar(entidadElegidaGuard)).toBe(true);

    void sesion.recargar();
    responderYo(null);
    expect(await ejecutar(entidadElegidaGuard)).toBe(true);
    expect(navegador.irALogin).not.toHaveBeenCalled();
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
